// Open the chapter's sealed pages with the site's own reader module.
// input.entry is pinned by Kotlin to https on the site host before this runs.
async (input) => {
    let challenge = null;
    let lastToken = input.token ?? null;
    const call = (fn, arg) => {
        if (typeof fn === "function") setTimeout(() => fn(arg));
    };
    window.turnstile = {
        render: (el, options) => {
            const opts = options ?? {};
            if (lastToken) {
                call(opts.callback, lastToken);
            } else {
                challenge = {
                    sitekey: opts.sitekey ?? null,
                    action: opts.action ?? null,
                    // The real API uses cData; accept both spellings.
                    cdata: opts.cData ?? opts.cdata ?? null,
                };
                if (typeof opts["error-callback"] === "function") {
                    call(opts["error-callback"]);
                } else if (typeof opts["expired-callback"] === "function") {
                    call(opts["expired-callback"]);
                }
                // With no callback to notify, fetchManifest's own failure
                // (or the empty-result check below) surfaces the challenge.
            }
            return "shim";
        },
        execute: (el, options) => {
            // Some integrations render first and execute later.
            if (lastToken) {
                call(options?.callback, lastToken);
            } else if (!challenge) {
                window.turnstile.render(el, options ?? {});
            } else {
                call(options?.["error-callback"]);
            }
        },
        reset: () => {},
        remove: () => {},
        getResponse: () => lastToken ?? "",
        isExpired: () => !lastToken,
    };

    const entry = await import(input.entry);
    const reader = Object.values(entry).find(
        (it) => it && typeof it.openReader === "function" && typeof it.fetchManifest === "function",
    );
    if (!reader) throw new Error("Reader module not found");

    const opened = reader.openReader(input.reader, input.chapterId);
    if (!opened) throw new Error("Reader sealed");
    let pages;
    try {
        pages = await reader.fetchManifest(opened, input.chapterId, input.seriesSlug, opened.q);
    } catch (e) {
        if (challenge && e && typeof e === "object") Object.assign(e, challenge);
        throw e;
    }
    if (!Array.isArray(pages) || pages.length === 0) {
        // An empty manifest after an unsolved challenge is the challenge,
        // not a successful empty chapter.
        const err = new Error(challenge ? "Turnstile challenge not solved" : "Reader returned no pages");
        if (challenge) Object.assign(err, challenge);
        throw err;
    }
    return pages.map((page) => ({
        n: page.n,
        src: page.src ?? null,
        srcset: page.srcset ?? null,
    }));
}
