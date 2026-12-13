package fork.core.library

import java.text.Normalizer

/**
 * The library duplicates detector (fork.80, the commission of 2026-12-13): a
 * read-only screen in Settings that walks the saved favourites — no network —
 * and groups the titles that are probably the same work saved twice, with the
 * linguistic normalization the owner pinned: lowercase, accents stripped,
 * punctuation gone, spaces collapsed — so «Sacerdote catastrófico» and
 * «Sacerdote catastrofico» fall in the same group.
 *
 * The signals, in the strength order the commission fixed:
 *
 * 1. [Signal.DESCRIPTION] — the ENTIRE normalized paragraph matches (minimum
 *    40 useful characters): confirmed duplicate even when the titles differ
 *    («Soy un genio invencible» = «Invincible Xueba System»);
 * 2. [Signal.TITLE] — the normalized title matches: suspicion, not certainty
 *    (the owner's real case: «God Of War» is TWO different works under one
 *    name) — these groups are flagged «same title, verify» so the screen shows
 *    cover and short description to tell them apart;
 * 3. [Signal.SAME_SOURCE_TITLE] — same source AND same normalized title:
 *    near-certain duplicate.
 *
 * A group keeps its strongest signal: a description match outranks a title
 * match; same-source + title outranks title alone. Groups of one are not
 * groups — a title without a twin never appears. The screen is read-only:
 * removing a copy is the caller's business, with confirmation (the
 * commission's strict rule — nothing is deleted without the owner's touch).
 */
object LibraryDuplicatesPolicy {

    /** Why a group of titles is together, strongest first (the commission's order). */
    enum class Signal {
        /** Identical normalized description (≥ 40 useful chars): confirmed duplicate. */
        DESCRIPTION,

        /** Same source + same normalized title: near-certain duplicate. */
        SAME_SOURCE_TITLE,

        /** Same normalized title alone: «same title, verify» — cover + short description shown. */
        TITLE,
    }

    /** The minimum useful length a description must have to confirm a duplicate. */
    const val MIN_DESCRIPTION_CHARS = 40

    /** One title of the library as the policy reads it (the sheet's saved data only). */
    data class Entry(
        val mangaId: Long,
        val title: String,
        val sourceId: Long,
        val description: String?,
        /** Chapters the saved copy has — the sheet's own count, never a network fetch. */
        val chapterCount: Int = 0,
    )

    /** A group of library entries that are probably the same work saved twice. */
    data class Group(
        val signal: Signal,
        /** The key the group formed around (normalized title or description prefix hash). */
        val key: String,
        val entries: List<Entry>,
    ) {
        /** Whether the group needs the owner to verify («same title, verify» flag). */
        val needsVerification: Boolean
            get() = signal == Signal.TITLE
    }

    /**
     * Groups the library's entries into duplicate groups. Pure: no Android, no
     * network, no database — the caller passes the saved sheets. The input
     * order is kept inside each group (the library's own order, deterministic).
     */
    fun groups(entries: List<Entry>): List<Group> {
        val byDescription = HashMap<Int, MutableList<Entry>>()
        val bySourceTitle = HashMap<Pair<Long, String>, MutableList<Entry>>()
        val byTitle = HashMap<String, MutableList<Entry>>()

        for (entry in entries) {
            val titleKey = normalize(entry.title)
            if (titleKey.isNotEmpty()) {
                byTitle.getOrPut(titleKey) { mutableListOf() }.add(entry)
                bySourceTitle.getOrPut(entry.sourceId to titleKey) { mutableListOf() }.add(entry)
            }
            val desc = usefulDescription(entry.description)
            if (desc != null) {
                byDescription.getOrPut(desc.hashCode()) { mutableListOf() }.add(entry)
            }
        }

        // A title (or description) appearing twice INSIDE the same normalized key
        // but on the same manga row (impossible for ids) is not a case: ids are
        // unique. What CAN happen is the same work saved from two sources with
        // the same normalized title — the strongest signal decides.
        val groups = mutableListOf<Group>()

        // Description matches first (strongest): a group per description key
        // with 2+ entries. Entries in a description group are claimed; their
        // title-only twins still form their own (weaker) group below — the owner
        // sees both signals, the strongest labelled.
        val claimedByDescription = mutableSetOf<Long>()
        for ((key, groupEntries) in byDescription) {
            if (groupEntries.size >= 2) {
                groupEntries.forEach { claimedByDescription.add(it.mangaId) }
                groups.add(Group(Signal.DESCRIPTION, "desc:$key", groupEntries.toList()))
            }
        }

        for ((key, groupEntries) in bySourceTitle) {
            if (groupEntries.size >= 2) {
                // fork.81 correction 4: «near-certain» needs the description
                // comparison to have been possible in EVERY copy — a missing or
                // too-short synopsis on either side means the sheets were never
                // compared, so the group degrades to «same title, verify»
                // (never confirmed without comparable descriptions).
                val allComparable = groupEntries.all { usefulDescription(it.description) != null }
                val signal = if (allComparable) Signal.SAME_SOURCE_TITLE else Signal.TITLE
                groups.add(Group(signal, "src-title:$key", groupEntries.toList()))
            }
        }

        for ((key, groupEntries) in byTitle) {
            if (groupEntries.size >= 2) {
                groups.add(Group(Signal.TITLE, "title:$key", groupEntries.toList()))
            }
        }

        // Deduplicate the REPORT, not the data: same-source+title groups and
        // title groups with the exact same entry set collapse to their strongest
        // signal; a description group never collapses with a title group
        // (different evidence, both real).
        return collapse(groups, claimedByDescription)
    }

    /**
     * Collapses groups with identical entry sets keeping the strongest signal;
     * description groups are kept as they are (their evidence is distinct).
     */
    private fun collapse(groups: List<Group>, claimedByDescription: Set<Long>): List<Group> {
        val byEntries = LinkedHashMap<String, Group>()
        for (group in groups) {
            val idSet = group.entries.map { it.mangaId }.sorted().joinToString(",")
            if (group.signal == Signal.DESCRIPTION) {
                byEntries[idSet] = group
                continue
            }
            val existing = byEntries[idSet]
            if (existing == null || group.signal.ordinal < existing.signal.ordinal) {
                // Keep the strongest (lowest ordinal): SAME_SOURCE_TITLE beats TITLE.
                byEntries[idSet] = group
            }
        }
        // Title-only groups whose every entry already belongs to a DESCRIPTION
        // group carry no new information: the confirmed duplicate is reported
        // once, with its strongest signal.
        return byEntries.values.filter { group ->
            group.signal != Signal.TITLE || group.entries.any { it.mangaId !in claimedByDescription }
        }
    }

    /**
     * The normalization the commission pinned: lowercase, accents stripped,
     * punctuation removed, spaces collapsed. Empty for blank titles.
     */
    fun normalize(text: String): String {
        val lowered = text.trim().lowercase()
        val decomposed = Normalizer.normalize(lowered, Normalizer.Form.NFD)
        val stripped = decomposed.replace(Regex("\\p{Mn}+"), "")
        val alphanum = stripped.replace(Regex("[^\\p{L}\\p{Nd}\\s]"), " ")
        return alphanum.replace(Regex("\\s+"), " ").trim()
    }

    /**
     * The description as a comparison key when it is long enough to be evidence
     * (≥ [MIN_DESCRIPTION_CHARS] useful characters after normalization); null
     * when it is too short or missing — a two-word synopsis confirms nothing.
     */
    fun usefulDescription(description: String?): String? {
        if (description == null) return null
        val normalized = normalize(description)
        return normalized.takeIf { it.length >= MIN_DESCRIPTION_CHARS }
    }
}
