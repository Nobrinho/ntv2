package com.ntv2.app.core.telegram.tdlib

import java.text.Normalizer

// Tags técnicas comuns em nomes de arquivo/legendas de vídeo (fonte, qualidade, codec, áudio).
internal val VIDEO_TECH_TAGS: Set<String> = setOf(
    "hdcam", "cam", "ts", "tc", "hdts", "hdtc", "telesync", "telecine",
    "hdrip", "dvdrip", "dvdscr", "brrip", "bdrip", "bluray", "blu-ray",
    "webdl", "web-dl", "webrip", "web", "hdtv", "hdr", "sdr",
    "1080p", "720p", "480p", "2160p", "4k", "uhd", "fullhd",
    "x264", "x265", "h264", "h265", "hevc", "avc", "10bit",
    "aac", "ac3", "eac3", "dts", "mp3",
    "dual", "dualaudio", "remux", "nacional", "dublado", "dub", "legendado", "leg", "extended"
)

internal val VIDEO_EXTENSION_REGEX =
    Regex("\\.(mp4|mkv|avi|mov|m4v|webm|ts|wmv|flv|mpg|mpeg)$", RegexOption.IGNORE_CASE)

/** Normaliza para busca: sem acentos e em caixa baixa (para comparar termos de forma tolerante). */
internal fun normalizeForSearch(raw: String): String =
    java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
        .replace(RX_COMBINING_MARKS, "")
        .lowercase()

/**
 * Limpa o nome exibido: remove a extensão de vídeo, troca separadores (._) por espaço e descarta
 * tokens técnicos (HDCAM, DUBLADO, 1080p, x264...). Mantém separadores como "-" e anos. Retorna
 * vazio só se sobrar nada — nesse caso o chamador cai de volta para o nome bruto.
 */
internal fun cleanDisplayName(raw: String): String {
    val noExt = VIDEO_EXTENSION_REGEX.replace(raw.trim(), "")
    val spaced = noExt.replace('_', ' ').replace('.', ' ')
    val kept = spaced
        .split(RX_WHITESPACE)
        .filter { it.isNotBlank() }
        .filterNot { token ->
            val normalized = token.trim('(', ')', '[', ']', '{', '}').lowercase()
            normalized in VIDEO_TECH_TAGS
        }
    return kept.joinToString(" ")
        .replace(RX_EMPTY_BRACKETS, "")
        .replace(RX_WHITESPACE, " ")
        .trim()
        .trim('-', '|', '•', '_', ' ')
        .trim()
}


// Regex compilados uma vez (criar a cada chamada custava CPU no Fire TV, em caminhos por item/página).
internal val RX_BRACKETED = Regex("\\[.*?\\]|\\(.*?\\)")
internal val RX_COMBINING_MARKS = Regex("\\p{Mn}+")
private val RX_EMPTY_BRACKETS = Regex("\\(\\s*\\)|\\[\\s*\\]")
internal val RX_EPISODE_WORDS = Regex("epis|\\bep\\b|\\bep\\.?\\s*\\d|\\bcap\\b|capitulo|temporada|\\bs\\d+\\s*e\\d+\\b|\\bt\\d+\\b")
internal val RX_NON_ALNUM_SPACE = Regex("[^a-z0-9 ]")
internal val RX_NUMBERED_PREFIX = Regex("^\\s*\\d{1,3}\\s*[.)\\-]\\s")
internal val RX_WHITESPACE = Regex("\\s+")
