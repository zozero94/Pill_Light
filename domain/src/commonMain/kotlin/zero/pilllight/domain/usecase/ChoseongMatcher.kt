package zero.pilllight.domain.usecase

import kotlinx.coroutines.CancellationException
import zero.pilllight.core.model.DrugSummary
import zero.pilllight.core.model.ItemSeq
import zero.pilllight.domain.repository.DrugCatalogRepository

object ChoseongMatcher {
    private val CHOSEONG_TABLE = charArrayOf(
        'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ',
        'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ',
    )

    private val CHOSEONG_SET = CHOSEONG_TABLE.toSet()
    private val CONSECUTIVE_WHITESPACE_REGEX = Regex("\\s+")
    private val COMPAT_JAMO_RANGE = '\u3131'..'\u3163'

    fun normalizeManualDrugName(raw: String): String =
        raw.trim().replace(CONSECUTIVE_WHITESPACE_REGEX, " ")

    fun isChoseongOnly(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotEmpty() && trimmed.all { it in CHOSEONG_SET || it.isWhitespace() }
    }

    fun containsIncompleteHangulJamo(raw: String): Boolean =
        raw.any { it in COMPAT_JAMO_RANGE }

    fun isValidManualDrugName(raw: String): Boolean {
        val normalized = normalizeManualDrugName(raw)
        if (normalized.length < 2) return false
        if (containsIncompleteHangulJamo(normalized)) return false
        return normalized.any { it.isLetterOrDigit() }
    }

    fun extractChoseong(text: String): String = buildString(text.length) {
        for (ch in text) {
            if (ch in '\uAC00'..'\uD7A3') {
                val index = (ch.code - 0xAC00) / (21 * 28)
                append(CHOSEONG_TABLE[index])
            } else {
                append(ch.lowercaseChar())
            }
        }
    }

    fun matches(target: String, rawQuery: String): Boolean {
        val query = rawQuery.replace(" ", "").lowercase()
        if (query.isEmpty()) return true
        val normalizedTarget = target.replace(" ", "").lowercase()
        if (normalizedTarget.contains(query)) return true

        val targetChoseong = extractChoseong(normalizedTarget)
        if (query.all { it in CHOSEONG_SET || !it.isLetter() }) {
            return targetChoseong.contains(query)
        }

        // Mixed query (e.g. "ㅌㅇ레놀"): match each char against either literal or choseong
        if (query.length > normalizedTarget.length) return false
        for (start in 0..(normalizedTarget.length - query.length)) {
            var matched = true
            for (i in query.indices) {
                val q = query[i]
                val t = normalizedTarget[start + i]
                val tc = targetChoseong[start + i]
                val ok = if (q in CHOSEONG_SET) tc == q else t == q
                if (!ok) {
                    matched = false
                    break
                }
            }
            if (matched) return true
        }
        return false
    }

    fun rankMatch(target: String, rawQuery: String): Int {
        val query = rawQuery.replace(" ", "").lowercase()
        if (query.isEmpty()) return 2
        val normalizedTarget = target.replace(" ", "").lowercase()
        val targetChoseong = extractChoseong(normalizedTarget)
        return when {
            normalizedTarget.startsWith(query) || targetChoseong.startsWith(query) -> 0
            else -> 1
        }
    }
}

class SearchDrugsByChoseongUseCase(
    private val drugCatalogRepository: DrugCatalogRepository,
) {
    suspend operator fun invoke(query: String): List<DrugSummary> {
        val normalized = query.trim()
        val all = drugCatalogRepository.getAllDrugs()
        val localMatches = all
            .filter { ChoseongMatcher.matches(it.name, normalized) || ChoseongMatcher.matches(it.ingredientName, normalized) }
            .sortedWith(compareBy({ ChoseongMatcher.rankMatch(it.name, normalized) }, { it.name }))

        if (normalized.length < 2 || localMatches.size >= 5) {
            return localMatches
        }

        val remoteMatches = try {
            drugCatalogRepository.searchRemoteDrugs(normalized)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }

        if (remoteMatches.isEmpty()) return localMatches
        val seen = HashSet<ItemSeq>(localMatches.size + remoteMatches.size)
        return buildList {
            localMatches.forEach { if (seen.add(it.itemSeq)) add(it) }
            remoteMatches.forEach { if (seen.add(it.itemSeq)) add(it) }
        }
    }
}
