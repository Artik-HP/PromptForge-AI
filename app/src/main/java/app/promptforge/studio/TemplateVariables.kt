package app.promptforge.studio

private val placeholder = Regex("""\{\{[ \t]*([\p{L}][\p{L}\p{N}_-]{0,39})[ \t]*\}\}""")
const val MAX_TEMPLATE_VARIABLES = 12
const val MAX_TEMPLATE_VALUE = 4000

fun templateVariables(body: String): List<String> {
    requireTextSize(body)
    val names = placeholder.findAll(body).map { it.groupValues[1] }.distinct()
        .take(MAX_TEMPLATE_VARIABLES + 1).toList()
    require(names.size <= MAX_TEMPLATE_VARIABLES) { "template_variables_limit" }
    return names
}

fun fillTemplate(body: String, values: Map<String, String>): String {
    val names = templateVariables(body)
    require(names.all { values[it]?.let { value -> value.isNotBlank() && value.length <= MAX_TEMPLATE_VALUE } == true }) {
        "template_values_required"
    }
    return buildString {
        var cursor = 0
        for (match in placeholder.findAll(body)) {
            val value = values.getValue(match.groupValues[1])
            require(length + match.range.first - cursor + value.length <= MAX_TEXT) { "text_limit" }
            append(body, cursor, match.range.first)
            append(value)
            cursor = match.range.last + 1
        }
        require(length + body.length - cursor <= MAX_TEXT) { "text_limit" }
        append(body, cursor, body.length)
    }
}
