package fork.core.network

/**
 * Disparo y memoria del respaldo WebView (decisión del presidente, 2026-12-31,
 * sobre la evidencia del probador de estatus de fuentes del mismo día: 321
 * fuentes, 301 OK, 18 caídas, 1 error falso).
 *
 * El diseño que reemplaza: el respaldo se disparaba ante casi cualquier fallo
 * (W1: todo código del conjunto de disparo; W2: cualquier IOException), así
 * que la pasada rápida pagaba un intento de navegador — hasta 20 s, con
 * candado por host — también ante fallos que un navegador no puede rescatar.
 * Medido en el probador de ese día: los 522 quemaron ~103–117 s por fuente
 * entre las dos puertas y los errores de certificado, ~76 s.
 *
 * El diseño nuevo clasifica el fallo ANTES de disparar:
 *  - Corrección del mismo día: el caso Ikigai Mangas («Timed out waiting for
 *    WebView after 20s» en la puerta de búsqueda, con la directa sana) NO es
 *    de este respaldo — ese error lo lanza la maquinaria WebView de las
 *    extensiones (su bypass de Cloudflare, con los solvers ocupados), una
 *    puerta distinta que esta policy no gobierna. La evidencia que sí es de
 *    este respaldo: el registro del motor muestra intentos disparados por
 *    SSLHandshakeException (es.novelcool.com) y los tiempos del probador —
 *    Gremory Mangas y Kazoku Den tardaron ~76 s por fuente cayendo por
 *    certificado, y con el disparo clasificado caen en ~1,5 s.
 *  - [FallbackFailureClass.WALL]: muro anti-bot (403, 429, página de desafío).
 *    Es lo único que un navegador rescata en el acto: dispara siempre (manda
 *    el enfriamiento por host de siempre).
 *  - [FallbackFailureClass.DOUBTFUL]: podría ser un muro disfrazado (el resto
 *    del conjunto histórico: 401, 404/410 de D-A, demás 4xx deterministas y
 *    5xx no-origen, IOException genérica). Dispara solo si el host no tiene
 *    un veredicto «no rescatar» vigente: un intento pagado por ventana y host
 *    (ver [FallbackHostMemory]); el repaso lento de estos casos es la pasada
 *    en calma, no la pasada rápida.
 *  - [FallbackFailureClass.NEVER]: un navegador no lo rescata — DNS muerto,
 *    timeout propio, TLS/certificado roto, origen caído (520–524 de
 *    Cloudflare). Falla rápido con su error real, sin intento.
 *
 * Policy pura (ADR-001): la clasificación de la excepción llega como nombre
 * simple de clase, el mismo dato que el registro del motor ya guarda
 * (`triggerErrorKind`), así que la tabla es testeable en JVM sin Android.
 */
enum class FallbackFailureClass {
    WALL,
    DOUBTFUL,
    NEVER,
}

/** Clase de error de red, derivada del nombre simple de la excepción. */
enum class FallbackErrorKind {
    NONE,
    TIMEOUT,
    TLS,
    UNKNOWN_HOST,
    OTHER,
}

object FallbackTriggerPolicy {

    /**
     * Maps an exception's simple class name to its [FallbackErrorKind]. The
     * wiring passes `cause.javaClass.simpleName`; subclasses the table does
     * not know land in [FallbackErrorKind.OTHER] (doubtful: one paid attempt
     * per window decides them, per [FallbackHostMemory]).
     */
    fun errorKindOf(exceptionSimpleName: String?): FallbackErrorKind = when {
        exceptionSimpleName == null -> FallbackErrorKind.NONE
        exceptionSimpleName == "UnknownHostException" -> FallbackErrorKind.UNKNOWN_HOST
        exceptionSimpleName.contains("Timeout") ||
            exceptionSimpleName == "InterruptedIOException" -> FallbackErrorKind.TIMEOUT
        exceptionSimpleName.contains("SSL") ||
            exceptionSimpleName.contains("Cert") -> FallbackErrorKind.TLS
        else -> FallbackErrorKind.OTHER
    }

    /**
     * The class of a failed primary attempt. [challengePage] (a success code
     * whose body is an anti-bot wall) is a wall by definition. An error kind
     * decides before the status code: the wiring never sends both, and a
     * network failure's code slot is empty anyway.
     */
    fun classify(
        statusCode: Int?,
        errorKind: FallbackErrorKind,
        challengePage: Boolean,
    ): FallbackFailureClass {
        if (challengePage) return FallbackFailureClass.WALL
        when (errorKind) {
            FallbackErrorKind.UNKNOWN_HOST,
            FallbackErrorKind.TLS,
            FallbackErrorKind.TIMEOUT,
            -> return FallbackFailureClass.NEVER
            FallbackErrorKind.OTHER -> return FallbackFailureClass.DOUBTFUL
            FallbackErrorKind.NONE -> Unit
        }
        val code = statusCode ?: return FallbackFailureClass.NEVER
        return when {
            code == 403 || code == 429 -> FallbackFailureClass.WALL
            // Cloudflare origin-down family: the origin is dead or
            // unreachable; a browser receives the same code.
            code in 520..524 -> FallbackFailureClass.NEVER
            code in DOUBTFUL_CODES -> FallbackFailureClass.DOUBTFUL
            else -> FallbackFailureClass.NEVER
        }
    }

    /**
     * The historical trigger set minus the classes decided above: 403/429 are
     * WALL, 520–524 are NEVER. 401 stays doubtful (the owner's 2026-12-16
     * door-specific case earns its attempt through the host memory: a rescue
     * marks the host WALL_KNOWN and later failures skip the doubt). 404/410
     * stay doubtful per D-A (soft-404 walls): their WebView try now happens
     * once per window instead of on every pass.
     */
    private val DOUBTFUL_CODES: Set<Int> =
        setOf(401, 404, 405, 406, 409, 410, 425) + (500..599).toSet()
}
