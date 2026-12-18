package com.citigen.reader.data.scientific

sealed interface QueryNode {
    data class Term(val value: String, val isPhrase: Boolean) : QueryNode
    data class Not(val child: QueryNode) : QueryNode
    data class And(val left: QueryNode, val right: QueryNode) : QueryNode
    data class Or(val left: QueryNode, val right: QueryNode) : QueryNode
}

/**
 * Small recursive-descent parser for the boolean syntax users type into the
 * Science search box. Uppercase AND/OR/NOT are operators, `-term` negates,
 * parentheses group, and adjacent words mean AND. The AST is compiled to each
 * provider's native query dialect so the same expression works everywhere.
 */
object BooleanQueryParser {

    private sealed interface Token {
        data object LParen : Token
        data object RParen : Token
        data object And : Token
        data object Or : Token
        data object Not : Token
        data class Word(val text: String, val isPhrase: Boolean) : Token
    }

    fun parse(rawQuery: String): QueryNode? {
        val tokens = tokenize(rawQuery)
        if (tokens.isEmpty()) return null
        return Parser(tokens).parseOr()
    }

    fun toArxiv(rawQuery: String, searchType: ScientificSearchType): String {
        val node = parse(rawQuery) ?: return rawQuery.trim()
        val prefix = when (searchType) {
            ScientificSearchType.TITLE -> "ti"
            ScientificSearchType.AUTHOR -> "au"
            ScientificSearchType.SUBJECT -> "abs"
            ScientificSearchType.ALL -> "all"
        }
        return emitArxiv(node, prefix, isRoot = true)
    }

    fun toEuropePmc(rawQuery: String, searchType: ScientificSearchType): String {
        val node = parse(rawQuery) ?: return rawQuery.trim()
        val prefix = when (searchType) {
            ScientificSearchType.TITLE -> "TITLE:"
            ScientificSearchType.AUTHOR -> "AUTH:"
            ScientificSearchType.SUBJECT -> "SUBJECT:"
            ScientificSearchType.ALL -> ""
        }
        return emitEuropePmc(node, prefix, isRoot = true)
    }

    fun toOpenAlex(rawQuery: String): String {
        val node = parse(rawQuery) ?: return rawQuery.trim()
        return emitOpenAlex(node, isRoot = true)
    }

    fun toWebSearch(rawQuery: String): String {
        val node = parse(rawQuery) ?: return rawQuery.trim()
        return emitWebSearch(node, isRoot = true)
    }

    private fun emitArxiv(node: QueryNode, prefix: String, isRoot: Boolean): String = when (node) {
        is QueryNode.Term -> {
            val clean = node.value.replace("\"", "")
            if (node.isPhrase || clean.contains(' ')) "$prefix:\"$clean\"" else "$prefix:$clean"
        }
        is QueryNode.Not -> {
            // arXiv only supports binary ANDNOT, so a standalone NOT falls
            // back to the positive term rather than producing invalid syntax.
            emitArxiv(node.child, prefix, isRoot = false)
        }
        is QueryNode.And -> {
            val expr = if (node.right is QueryNode.Not) {
                "${emitArxiv(node.left, prefix, false)} ANDNOT " +
                    emitArxiv(node.right.child, prefix, false)
            } else {
                "${emitArxiv(node.left, prefix, false)} AND " +
                    emitArxiv(node.right, prefix, false)
            }
            if (isRoot) expr else "($expr)"
        }
        is QueryNode.Or -> {
            val expr = "${emitArxiv(node.left, prefix, false)} OR " +
                emitArxiv(node.right, prefix, false)
            if (isRoot) expr else "($expr)"
        }
    }

    private fun emitEuropePmc(
        node: QueryNode,
        prefix: String,
        isRoot: Boolean,
    ): String = when (node) {
        is QueryNode.Term -> {
            val clean = node.value.replace("\"", "")
            if (node.isPhrase || clean.contains(' ')) "$prefix\"$clean\"" else "$prefix$clean"
        }
        is QueryNode.Not -> "NOT ${emitEuropePmc(node.child, prefix, false)}"
        is QueryNode.And -> {
            val expr = if (node.right is QueryNode.Not) {
                "${emitEuropePmc(node.left, prefix, false)} NOT " +
                    emitEuropePmc(node.right.child, prefix, false)
            } else {
                "${emitEuropePmc(node.left, prefix, false)} AND " +
                    emitEuropePmc(node.right, prefix, false)
            }
            if (isRoot) expr else "($expr)"
        }
        is QueryNode.Or -> {
            val expr = "${emitEuropePmc(node.left, prefix, false)} OR " +
                emitEuropePmc(node.right, prefix, false)
            if (isRoot) expr else "($expr)"
        }
    }

    private fun emitOpenAlex(node: QueryNode, isRoot: Boolean): String = when (node) {
        is QueryNode.Term -> {
            val clean = node.value.replace("\"", "")
            if (node.isPhrase || clean.contains(' ')) "\"$clean\"" else clean
        }
        is QueryNode.Not -> "NOT ${emitOpenAlex(node.child, false)}"
        is QueryNode.And -> {
            val expr = if (node.right is QueryNode.Not) {
                "${emitOpenAlex(node.left, false)} NOT " +
                    emitOpenAlex(node.right.child, false)
            } else {
                "${emitOpenAlex(node.left, false)} AND " + emitOpenAlex(node.right, false)
            }
            if (isRoot) expr else "($expr)"
        }
        is QueryNode.Or -> {
            val expr = "${emitOpenAlex(node.left, false)} OR " +
                emitOpenAlex(node.right, false)
            if (isRoot) expr else "($expr)"
        }
    }

    private fun emitWebSearch(node: QueryNode, isRoot: Boolean): String = when (node) {
        is QueryNode.Term -> {
            val clean = node.value.replace("\"", "")
            if (node.isPhrase || clean.contains(' ')) "\"$clean\"" else clean
        }
        is QueryNode.Not -> "-${emitWebSearch(node.child, false)}"
        is QueryNode.And -> {
            val expr = "${emitWebSearch(node.left, false)} " +
                emitWebSearch(node.right, false)
            if (isRoot) expr else "($expr)"
        }
        is QueryNode.Or -> {
            val expr = "${emitWebSearch(node.left, false)} OR " +
                emitWebSearch(node.right, false)
            if (isRoot) expr else "($expr)"
        }
    }

    private fun tokenize(input: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        val n = input.length

        while (i < n) {
            val c = input[i]
            when {
                c.isWhitespace() -> i++
                c == '(' -> {
                    tokens += Token.LParen
                    i++
                }
                c == ')' -> {
                    tokens += Token.RParen
                    i++
                }
                c == '-' && i + 1 < n && !input[i + 1].isWhitespace() -> {
                    tokens += Token.Not
                    i++
                }
                c == '"' -> {
                    val end = input.indexOf('"', startIndex = i + 1)
                    if (end == -1) {
                        val phrase = input.substring(i + 1).trim()
                        if (phrase.isNotEmpty()) tokens += Token.Word(phrase, isPhrase = true)
                        i = n
                    } else {
                        val phrase = input.substring(i + 1, end).trim()
                        if (phrase.isNotEmpty()) tokens += Token.Word(phrase, isPhrase = true)
                        i = end + 1
                    }
                }
                else -> {
                    val start = i
                    while (
                        i < n &&
                        !input[i].isWhitespace() &&
                        input[i] != '(' &&
                        input[i] != ')' &&
                        input[i] != '"'
                    ) {
                        i++
                    }
                    val word = input.substring(start, i)
                    tokens += when (word) {
                        "AND" -> Token.And
                        "OR" -> Token.Or
                        "NOT" -> Token.Not
                        else -> Token.Word(word, isPhrase = false)
                    }
                }
            }
        }
        return tokens
    }

    private class Parser(private val tokens: List<Token>) {
        private var pos = 0

        private fun peek(): Token? = tokens.getOrNull(pos)
        private fun consume(): Token? = tokens.getOrNull(pos++)

        fun parseOr(): QueryNode? {
            var left = parseAnd() ?: return null
            while (peek() is Token.Or) {
                consume()
                val right = parseAnd() ?: break
                left = QueryNode.Or(left, right)
            }
            return left
        }

        private fun parseAnd(): QueryNode? {
            var left = parseNot() ?: return null
            while (true) {
                when (peek()) {
                    is Token.And -> {
                        consume()
                        val right = parseNot() ?: break
                        left = QueryNode.And(left, right)
                    }
                    is Token.Word, is Token.LParen, is Token.Not -> {
                        val right = parseNot() ?: break
                        left = QueryNode.And(left, right)
                    }
                    else -> break
                }
            }
            return left
        }

        private fun parseNot(): QueryNode? {
            if (peek() is Token.Not) {
                consume()
                val child = parseNot() ?: return null
                return QueryNode.Not(child)
            }
            return parsePrimary()
        }

        private fun parsePrimary(): QueryNode? = when (val token = peek()) {
            is Token.LParen -> {
                consume()
                val inner = parseOr()
                if (peek() is Token.RParen) consume()
                inner
            }
            is Token.Word -> {
                consume()
                QueryNode.Term(token.text, token.isPhrase)
            }
            else -> null
        }
    }
}
