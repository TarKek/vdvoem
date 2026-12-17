package app.vdvoem.core.domain.model

/** Проверяем адрес без зависящих от платформы Unicode-классов Regex. */
fun isWebLink(value: String): Boolean {
    val address = when {
        value.startsWith("https://", ignoreCase = true) -> value.substring(8)
        value.startsWith("http://", ignoreCase = true) -> value.substring(7)
        else -> return false
    }
    if (address.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
    val authority = address.takeWhile { it !in "/?#" }
    val host = authority.substringBefore(':')
    if (host.none { it.isLetterOrDigit() } || host.any { !it.isLetterOrDigit() && it !in ".-" }) return false
    if (':' !in authority) return true
    val port = authority.substringAfter(':')
    return port.length in 1..5 && port.all { it in '0'..'9' } &&
        port.toInt() in 1..65535
}
