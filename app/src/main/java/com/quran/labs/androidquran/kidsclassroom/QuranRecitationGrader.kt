package com.quran.labs.androidquran.kidsclassroom

import com.quran.data.model.SuraAyah
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Implements the Two-Tier Quranic Text & Tashkeel Grader specified in `ANDROID_AI_STUDIO_GUIDE.md` (§4.4):
 *
 * 1. **CTC Greedy Decode**:
 *    `pred[t] = argmax_c(logprobs[t, c])`, collapse consecutive duplicates, drop `blank_id == 1024`,
 *    join `vocab[id]`, replace `"▁"` (`\u2581`) with `" "`, trim, and split into `hypWords`.
 * 2. **Phonetic Rasm Skeleton (`phoneticRasm(word)`)**:
 *    Remove diacritics `[\u064B-\u065F\u0670\u06D6-\u06ED]`, normalize `[أإآٱءؤئ] -> "ا"`, `"ى" -> "ي"`,
 *    `"ة" -> "ه"`, remove all `"ا"`.
 *    Rasm matches iff `hr == rr || hr == qr` OR `(rr.length >= 5 && max(ratio(rr, hr), ratio(qr, hr)) >= 0.88)`.
 *    Never lowers `0.88` on short words so letter/Makharij errors (`سراط` vs `صراط`, `الدالين` vs `الضالين`)
 *    are caught as `WORD_ERROR`.
 * 3. **Internal & Ending Harakah Check (`findTashkeelMismatch`)**:
 *    Active vowels: `َ (\u064E)`, `ُ (\u064F)`, `ِ (\u0650)`, `ً (\u064B)`, `ٌ (\u064C)`, `ٍ (\u064D)`.
 *    Compares both final active vowel (ignoring trailing `\u0651` shaddah / `\u0652` sukoon) and medial
 *    `(consonant, activeVowel)` pairs against **both** `normalized_words[i]` and `qari_onnx_words[i]`.
 * 4. **Selective Monotonic BPE Token Posteriors & Weighted Score**:
 *    `Score = round(100 * (0.55 * S_word + 0.25 * S_tashkeel + 0.20 * S_conf), 1)`
 *    `passed = (Score >= 65.0 && S_word >= 0.65)`.
 */
object QuranRecitationGrader {

  private val DIACRITICS_REGEX = Regex("[\u064B-\u065F\u0670\u06D6-\u06ED]")
  private val HAMZA_VARIANTS_REGEX = Regex("[أإآٱءؤئ]")

  private val ACTIVE_VOWELS = setOf(
    '\u064E', // Fatha
    '\u064F', // Damma
    '\u0650', // Kasra
    '\u064B', // Fathatan
    '\u064C', // Dammatan
    '\u064D'  // Kasratan
  )

  private const val SHADDAH = '\u0651'
  private const val SUKOON = '\u0652'
  private const val FATHA = '\u064E'
  private const val DAMMA = '\u064F'
  private const val KASRA = '\u0650'
  private const val FATHATAN = '\u064B'
  private const val DAMMATAN = '\u064C'
  private const val KASRATAN = '\u064D'

  private val ISTIADHAH_RASMS = listOf("عوذ", "بلله", "من", "لشيطن", "لرجيم")
  private val BASMALAH_RASMS = listOf("بسم", "لله", "لرحمن", "لرحيم")

  data class DecodedWordsWithConfidences(
    val words: List<String>,
    val wordConfidences: FloatArray
  )

  /**
   * Produces a `TurnEvaluationResult` when VAD detects no speech (`peakRms < 0.004f` or `< 100ms`).
   */
  fun buildNoSpeechResult(suraAyah: SuraAyah, turn: TurnSpec): TurnEvaluationResult {
    val wordCount = turn.uthmaniWords.size
    val grades = List(wordCount) { idx ->
      val norm = turn.normalizedWords.getOrElse(idx) { turn.uthmaniWords[idx] }
      WordGrade(
        wordIndexInTurn = idx,
        mushafWordPosition = turn.wordStartIdx + idx + 1,
        uthmaniWord = turn.uthmaniWords[idx],
        normalizedWord = norm,
        status = WordGradeStatus.MISSING,
        tokenConfidence = 0f,
        matchedHypWord = null
      )
    }
    return TurnEvaluationResult(
      suraAyah = suraAyah,
      turnIndex = turn.turnIndex,
      totalTurns = turn.totalTurns,
      scorePercent = 0.0,
      wordAccuracy = 0.0,
      tashkeelAccuracy = 0.0,
      confidenceScore = 0.0,
      passed = false,
      noSpeechDetected = true,
      decodedTranscript = "",
      wordGrades = grades
    )
  }

  /**
   * Greedy CTC decoding from `logprobs` (`[T_out][1025]`).
   */
  fun greedyCtcDecode(
    logprobs: Array<FloatArray>,
    vocab: Array<String>,
    blankId: Int = FastConformerAsrEngine.BLANK_ID
  ): List<String> = greedyCtcDecodeWithConfidences(logprobs, vocab, blankId).words

  /**
   * Greedy CTC decoding that also tracks the true per-word mean peak BPE posterior
   * `exp(logprobs[t, bestId])`. Because `fastconformer_full_mixed.onnx` emits sukoon-free BPE
   * tokens while JSON `token_ids` may include sukoon variants, using decoded-word posteriors
   * prevents false confidence penalties on correctly recited words.
   */
  fun greedyCtcDecodeWithConfidences(
    logprobs: Array<FloatArray>,
    vocab: Array<String>,
    blankId: Int = FastConformerAsrEngine.BLANK_ID
  ): DecodedWordsWithConfidences {
    if (logprobs.isEmpty()) {
      return DecodedWordsWithConfidences(emptyList(), FloatArray(0))
    }

    val words = mutableListOf<String>()
    val confs = mutableListOf<Float>()
    val curWord = StringBuilder()
    var curProbSum = 0f
    var curPieceCount = 0

    fun flushWord() {
      val trimmed = curWord.toString().trim()
      if (trimmed.isNotEmpty()) {
        val avgConf = if (curPieceCount > 0) (curProbSum / curPieceCount).coerceIn(0f, 1f) else 0f
        for (part in trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
          words.add(part)
          confs.add(avgConf)
        }
      }
      curWord.setLength(0)
      curProbSum = 0f
      curPieceCount = 0
    }

    var prevId = -1
    var runMaxLogProb = -30f
    var runActiveId = -1

    fun emitPiece(tokId: Int, peakLogProb: Float) {
      if (tokId == blankId || tokId !in vocab.indices) return
      val piece = vocab[tokId]
      if (piece.isEmpty()) return
      val prob = exp(peakLogProb.coerceIn(-30f, 0f))
      if (piece.startsWith('\u2581')) {
        flushWord()
        val body = piece.substring(1)
        if (body.isNotEmpty()) {
          curWord.append(body)
          curProbSum += prob
          curPieceCount++
        }
      } else {
        curWord.append(piece)
        curProbSum += prob
        curPieceCount++
      }
    }

    for (t in logprobs.indices) {
      val frame = logprobs[t]
      if (frame.isEmpty()) continue
      var bestId = 0
      var bestVal = frame[0]
      for (c in 1 until frame.size) {
        if (frame[c] > bestVal) {
          bestVal = frame[c]
          bestId = c
        }
      }
      if (bestId == prevId) {
        if (bestVal > runMaxLogProb) runMaxLogProb = bestVal
      } else {
        if (runActiveId != -1) {
          emitPiece(runActiveId, runMaxLogProb)
        }
        prevId = bestId
        if (bestId != blankId) {
          runActiveId = bestId
          runMaxLogProb = bestVal
        } else {
          runActiveId = -1
          runMaxLogProb = -30f
        }
      }
    }
    if (runActiveId != -1) {
      emitPiece(runActiveId, runMaxLogProb)
    }
    flushWord()

    return DecodedWordsWithConfidences(words, confs.toFloatArray())
  }

  /**
   * Computes the Phonetic Rasm skeleton of a Quranic word.
   */
  fun phoneticRasm(word: String): String {
    if (word.isEmpty()) return ""
    val noMarks = word.replace(DIACRITICS_REGEX, "")
      .replace("ـ", "")
      .replace(HAMZA_VARIANTS_REGEX, "ا")
      .replace('ى', 'ي')
      .replace('ة', 'ه')
      .replace("ا", "")
    val sb = StringBuilder(noMarks.length)
    for (ch in noMarks) {
      if (ch in '\u0621'..'\u064A') {
        sb.append(ch)
      }
    }
    return sb.toString()
  }

  /**
   * Checks whether `hypWord` matches `refNormWord` (or `qariOnnxWord`) in Phonetic Rasm skeleton.
   */
  fun rasmMatches(
    hypWord: String,
    refNormWord: String,
    qariOnnxWord: String = refNormWord
  ): Boolean = matchesPhoneticRasm(hypWord, refNormWord, qariOnnxWord)

  /**
   * Strips Uthmani Silat Ha prolongation suffixes (`ۥ` -> `و`, `ۦ` -> `ي`) when the normalized
   * dataset expands `لَّهُۥ -> لَّهُو` or `بِهِۦ -> بِهِي` while the ASR model decodes `لَهُ`/`بِهِ`.
   */
  private fun stripTrailingSilatHa(rasm: String): String {
    if (rasm.length >= 3 && (rasm.endsWith("هو") || rasm.endsWith("هي"))) {
      return rasm.substring(0, rasm.length - 1)
    }
    return rasm
  }

  /**
   * Checks whether `hypWord` matches either `refNormWord` or `qariOnnxWord` in Rasm skeleton.
   */
  fun matchesPhoneticRasm(hypWord: String, refNormWord: String, qariOnnxWord: String): Boolean {
    val hr = phoneticRasm(hypWord)
    val rr = phoneticRasm(refNormWord)
    val qr = phoneticRasm(qariOnnxWord.ifEmpty { refNormWord })

    if (hr.isEmpty() && rr.isEmpty()) return true
    if (hr.isEmpty() || rr.isEmpty()) return false
    if (hr == rr || hr == qr) return true

    // Uthmani Silat Ha tolerance (e.g. 112:4 لَّهُۥ -> لَّهُو vs ONNX لَهُ, 757 verses in Quran)
    val hrSilat = stripTrailingSilatHa(hr)
    val rrSilat = stripTrailingSilatHa(rr)
    val qrSilat = stripTrailingSilatHa(qr)
    if (hrSilat == rrSilat || hrSilat == qrSilat) return true

    // Only allow fuzzy >= 0.88 on long words (rr.length >= 5) so short words like صراط / الضالين
    // strictly require exact consonant skeleton match.
    if (rr.length >= 5) {
      val simRef = similarityRatio(rr, hr)
      val simQari = similarityRatio(qr, hr)
      if (max(simRef, simQari) >= 0.88) {
        return true
      }
    }
    return false
  }

  /**
   * Checks whether `hypWord` has an explicit active vowel (internal or ending harakah) that
   * conflicts with **both** `refNormWord` and `qariOnnxWord`.
   */
  fun hasTashkeelMismatch(
    hypWord: String,
    refNormWord: String,
    qariOnnxWord: String = refNormWord,
    isFinalWord: Boolean = false
  ): Boolean = findTashkeelMismatch(hypWord, refNormWord, qariOnnxWord, isFinalWord)

  /**
   * Checks whether `hypWord` has an explicit active vowel (internal or ending harakah) that
   * conflicts with **both** `refNormWord` and `qariOnnxWord`.
   */
  fun findTashkeelMismatch(
    hypWord: String,
    refNormWord: String,
    qariOnnxWord: String,
    isFinalWord: Boolean = false
  ): Boolean {
    val effectiveQari = qariOnnxWord.ifEmpty { refNormWord }
    val conflictsWithRef = hasExplicitVowelConflict(hypWord, refNormWord, isFinalWord)
    val conflictsWithQari = hasExplicitVowelConflict(hypWord, effectiveQari, isFinalWord)
    return conflictsWithRef && conflictsWithQari
  }

  private fun hasExplicitVowelConflict(
    hypWord: String,
    targetWord: String,
    isFinalWord: Boolean
  ): Boolean {
    // 1. Check final active vowel (ignoring trailing shaddah/sukoon)
    val hypFinal = extractFinalActiveVowel(hypWord)
    val targetFinal = extractFinalActiveVowel(targetWord)
    if (hypFinal != null && targetFinal != null && !vowelsCompatible(hypFinal, targetFinal, isFinalWord)) {
      return true
    }

    // 2. Check internal / per-consonant active vowels
    val hypPairs = extractConsonantVowelSequence(hypWord)
    val targetPairs = extractConsonantVowelSequence(targetWord)
    if (hypPairs.isEmpty() || targetPairs.isEmpty()) return false

    if (hypPairs.size == targetPairs.size) {
      for (i in hypPairs.indices) {
        val (hCons, hVowel) = hypPairs[i]
        val (tCons, tVowel) = targetPairs[i]
        val isLastCons = isFinalWord && i == hypPairs.lastIndex
        if (hCons == tCons && hVowel != null && tVowel != null && !vowelsCompatible(hVowel, tVowel, isLastCons)) {
          return true
        }
      }
    } else {
      // Align consonant-by-consonant when an alef/hamza carrier differs in length
      var tIdx = 0
      for ((idx, pair) in hypPairs.withIndex()) {
        val (hCons, hVowel) = pair
        while (tIdx < targetPairs.size && targetPairs[tIdx].first != hCons) {
          tIdx++
        }
        if (tIdx < targetPairs.size) {
          val tVowel = targetPairs[tIdx].second
          val isLastCons = isFinalWord && idx == hypPairs.lastIndex
          if (hVowel != null && tVowel != null && !vowelsCompatible(hVowel, tVowel, isLastCons)) {
            return true
          }
          tIdx++
        }
      }
    }
    return false
  }

  private fun vowelsCompatible(v1: Char, v2: Char, allowWaqfTanween: Boolean = false): Boolean {
    if (v1 == v2) return true
    // Madd al-Iwad pause/connected normalization converts fathatan <-> fatha (e.g. كُفُوًا <-> كُفُوَا)
    if ((v1 == FATHATAN && v2 == FATHA) || (v1 == FATHA && v2 == FATHATAN)) return true
    // On final word of an Ayah/turn, Waqf relaxes tanween dammatan/kasratan to damma/kasra (e.g. أَحَدٌ <-> أَحَدُ)
    if (allowWaqfTanween) {
      if ((v1 == DAMMATAN && v2 == DAMMA) || (v1 == DAMMA && v2 == DAMMATAN)) return true
      if ((v1 == KASRATAN && v2 == KASRA) || (v1 == KASRA && v2 == KASRATAN)) return true
    }
    return false
  }

  private fun extractFinalActiveVowel(word: String): Char? {
    for (i in word.length - 1 downTo 0) {
      val ch = word[i]
      if (ch == SHADDAH || ch == SUKOON) continue
      if (ch in ACTIVE_VOWELS) return ch
      if (ch in '\u0621'..'\u064A') {
        // Reached the final base letter without finding an active vowel on it;
        // if the final letter is a long vowel carrier (ا / و / ي), check the letter just before it
        if (ch == 'ا' || ch == 'و' || ch == 'ي' || ch == 'ى') {
          continue
        }
        return null
      }
    }
    return null
  }

  private fun extractConsonantVowelSequence(word: String): List<Pair<Char, Char?>> {
    val result = mutableListOf<Pair<Char, Char?>>()
    var currentConsonant: Char? = null
    var currentVowel: Char? = null

    for (ch in word) {
      val normalizedCh = when (ch) {
        'أ', 'إ', 'آ', 'ٱ', 'ء', 'ؤ', 'ئ' -> 'ا'
        'ى' -> 'ي'
        'ة' -> 'ه'
        else -> ch
      }
      if (normalizedCh in '\u0621'..'\u064A') {
        if (currentConsonant != null && currentConsonant != 'ا') {
          result.add(currentConsonant to currentVowel)
        }
        currentConsonant = normalizedCh
        currentVowel = null
      } else if (ch in ACTIVE_VOWELS) {
        currentVowel = ch
      }
    }
    if (currentConsonant != null && currentConsonant != 'ا') {
      result.add(currentConsonant to currentVowel)
    }
    return result
  }

  /**
   * Evaluates a child's recitation turn given ONNX `logprobs` (`[T_out][1025]`) and `vocab`.
   */
  fun evaluateTurn(
    suraAyah: SuraAyah,
    turn: TurnSpec,
    logprobs: Array<FloatArray>,
    vocab: Array<String>,
    blankId: Int = FastConformerAsrEngine.BLANK_ID,
    passThresholdPercent: Double = 65.0,
    minWordAccuracy: Double = 0.65
  ): TurnEvaluationResult {
    val decoded = greedyCtcDecodeWithConfidences(logprobs, vocab, blankId)
    val wordConfidences = computeSelectiveMonotonicTokenConfidences(
      turn = turn,
      logprobs = logprobs,
      vocab = vocab
    )
    return gradeDecodedWords(
      suraAyah = suraAyah,
      turn = turn,
      hypWords = decoded.words,
      wordConfidences = wordConfidences,
      passThresholdPercent = passThresholdPercent,
      minWordAccuracy = minWordAccuracy,
      decodedHypConfidences = decoded.wordConfidences
    )
  }

  private fun stripLeadingOpeningFormula(
    suraAyah: SuraAyah,
    turn: TurnSpec,
    hypWords: List<String>,
    hypConfs: FloatArray?
  ): Pair<List<String>, FloatArray?> {
    if (suraAyah.ayah != 1 || turn.turnIndex != 0 || hypWords.isEmpty()) {
      return hypWords to hypConfs
    }
    var idx = 0

    // 1. Strip optional leading Isti'adhah (أعوذ بالله من الشيطان الرجيم) on Ayah 1
    if (hypWords.size - idx > 2) {
      val firstRasm = phoneticRasm(hypWords[idx])
      if (firstRasm == "عوذ" || firstRasm == "عوذبلله") {
        var scan = idx
        var matched = 0
        while (scan < hypWords.size && scan - idx < 6) {
          val r = phoneticRasm(hypWords[scan])
          if (ISTIADHAH_RASMS.any { it == r || (r.length >= 4 && it.contains(r)) } || r == "عوذبلله") {
            matched++
            scan++
          } else {
            break
          }
        }
        if (matched >= 2 && scan < hypWords.size) {
          idx = scan
        }
      }
    }

    // 2. Strip optional leading Basmalah on Ayah 1 when Surah != 1
    if (suraAyah.sura != 1 && hypWords.size - idx > 2) {
      val firstRasm = phoneticRasm(hypWords[idx])
      if (firstRasm == "بسم" || firstRasm == "بسملله") {
        var scan = idx
        var matched = 0
        while (scan < hypWords.size && scan - idx < 5) {
          val r = phoneticRasm(hypWords[scan])
          if (BASMALAH_RASMS.contains(r) || r == "بسملله") {
            matched++
            scan++
          } else {
            break
          }
        }
        if (matched >= 2 && scan < hypWords.size) {
          idx = scan
        }
      }
    }

    if (idx == 0) return hypWords to hypConfs
    val slicedWords = hypWords.subList(idx, hypWords.size)
    val slicedConfs = hypConfs?.copyOfRange(min(idx, hypConfs.size), hypConfs.size)
    return slicedWords to slicedConfs
  }

  private fun matchesMergedTwoRefWords(
    hypWord: String,
    r1Norm: String,
    r1Qari: String,
    r2Norm: String,
    r2Qari: String
  ): Boolean {
    val hr = stripTrailingSilatHa(phoneticRasm(hypWord))
    if (hr.length < 3) return false
    val pairs = listOf(
      stripTrailingSilatHa(phoneticRasm(r1Norm)) to stripTrailingSilatHa(phoneticRasm(r2Norm)),
      stripTrailingSilatHa(phoneticRasm(r1Qari.ifEmpty { r1Norm })) to
        stripTrailingSilatHa(phoneticRasm(r2Qari.ifEmpty { r2Norm }))
    )
    for ((a, b) in pairs) {
      if (a.isEmpty() || b.isEmpty()) continue
      if (hr == a + b) return true
      // Idgham Bila Ghunnah / Noon Sakinah assimilation into Lam or Ra (e.g. يَكُن لَّهُ -> يَكُلَّهُ)
      if (a.endsWith('ن') && (b.startsWith('ل') || b.startsWith('ر'))) {
        if (hr == a.dropLast(1) + b) return true
      }
      // Identical boundary consonant assimilation (e.g. مِن نَّعِيم -> مِنَّعِيم)
      if (a.last() == b.first() && hr == a + b.drop(1)) return true
      if ((a + b).length >= 5 && similarityRatio(a + b, hr) >= 0.88) return true
    }
    return false
  }

  private fun normalizeWaslAndSplitHypotheses(
    refNormWords: List<String>,
    qariOnnxWords: List<String>,
    hypWords: List<String>,
    hypConfs: FloatArray?
  ): Pair<List<String>, FloatArray?> {
    if (hypWords.isEmpty() || refNormWords.isEmpty()) return hypWords to hypConfs
    val outWords = mutableListOf<String>()
    val outConfs = mutableListOf<Float>()
    var h = 0
    while (h < hypWords.size) {
      val hw = hypWords[h]
      val hc = hypConfs?.getOrElse(h) { 0f } ?: 0f

      // Case 1: 2 adjacent hyp tokens form 1 reference word (e.g. "ال" + "فَلَقِ" -> "الْفَلَقِ")
      if (h + 1 < hypWords.size) {
        val combined = hw + hypWords[h + 1]
        val combinedMatches = refNormWords.indices.any { idx ->
          val rn = refNormWords[idx]
          val rq = qariOnnxWords.getOrElse(idx) { rn }
          matchesPhoneticRasm(combined, rn, rq)
        }
        val singleMatches = refNormWords.indices.any { idx ->
          val rn = refNormWords[idx]
          val rq = qariOnnxWords.getOrElse(idx) { rn }
          matchesPhoneticRasm(hw, rn, rq)
        }
        if (combinedMatches && !singleMatches) {
          outWords.add(combined)
          val nextC = hypConfs?.getOrElse(h + 1) { hc } ?: hc
          outConfs.add((hc + nextC) * 0.5f)
          h += 2
          continue
        }
      }

      // Case 2: 1 merged Wasl/Idgham hyp token equals 2 consecutive reference words
      val matchesAnySingle = refNormWords.indices.any { idx ->
        val rn = refNormWords[idx]
        val rq = qariOnnxWords.getOrElse(idx) { rn }
        matchesPhoneticRasm(hw, rn, rq)
      }
      var expanded = false
      if (!matchesAnySingle) {
        for (idx in 0 until refNormWords.size - 1) {
          val r1n = refNormWords[idx]
          val r1q = qariOnnxWords.getOrElse(idx) { r1n }
          val r2n = refNormWords[idx + 1]
          val r2q = qariOnnxWords.getOrElse(idx + 1) { r2n }
          if (matchesMergedTwoRefWords(hw, r1n, r1q, r2n, r2q)) {
            outWords.add(r1n)
            outWords.add(r2n)
            outConfs.add(hc)
            outConfs.add(hc)
            expanded = true
            break
          }
        }
      }
      if (!expanded) {
        outWords.add(hw)
        outConfs.add(hc)
      }
      h++
    }
    return outWords to (if (hypConfs != null) outConfs.toFloatArray() else null)
  }

  /**
   * Grades decoded `hypWords` against `turn` reference words and per-word BPE confidences.
   */
  fun gradeDecodedWords(
    suraAyah: SuraAyah,
    turn: TurnSpec,
    hypWords: List<String>,
    wordConfidences: FloatArray,
    passThresholdPercent: Double = 65.0,
    minWordAccuracy: Double = 0.65,
    decodedHypConfidences: FloatArray? = null
  ): TurnEvaluationResult {
    val nRef = turn.uthmaniWords.size
    if (nRef == 0) {
      return TurnEvaluationResult(
        suraAyah = suraAyah,
        turnIndex = turn.turnIndex,
        totalTurns = turn.totalTurns,
        scorePercent = 100.0,
        wordAccuracy = 1.0,
        tashkeelAccuracy = 1.0,
        confidenceScore = 1.0,
        passed = true,
        noSpeechDetected = false,
        decodedTranscript = hypWords.joinToString(" "),
        wordGrades = emptyList()
      )
    }

    val (strippedWords, strippedConfs) = stripLeadingOpeningFormula(
      suraAyah = suraAyah,
      turn = turn,
      hypWords = hypWords,
      hypConfs = decodedHypConfidences
    )
    val (effectiveHypWords, effectiveHypConfs) = normalizeWaslAndSplitHypotheses(
      refNormWords = turn.normalizedWords,
      qariOnnxWords = turn.qariOnnxWords,
      hypWords = strippedWords,
      hypConfs = strippedConfs
    )

    val alignedHypIndices = alignReferenceToHypothesis(
      refNormWords = turn.normalizedWords,
      qariOnnxWords = turn.qariOnnxWords,
      hypWords = effectiveHypWords
    )

    val grades = mutableListOf<WordGrade>()
    val effectiveWordConfs = FloatArray(nRef)
    var rasmCorrectCount = 0
    var tashkeelCleanCount = 0

    for (i in 0 until nRef) {
      val uthmani = turn.uthmaniWords[i]
      val refNorm = turn.normalizedWords.getOrElse(i) { uthmani }
      val qariWord = turn.qariOnnxWords.getOrElse(i) { refNorm }
      val tokenConf = wordConfidences.getOrElse(i) { 0f }.coerceIn(0f, 1f)
      val hypIdx = alignedHypIndices[i]

      if (hypIdx == -1) {
        val cappedConf = min(tokenConf, 0.25f)
        effectiveWordConfs[i] = cappedConf
        grades.add(
          WordGrade(
            wordIndexInTurn = i,
            mushafWordPosition = turn.wordStartIdx + i + 1,
            uthmaniWord = uthmani,
            normalizedWord = refNorm,
            status = WordGradeStatus.MISSING,
            tokenConfidence = cappedConf,
            matchedHypWord = null
          )
        )
        continue
      }

      val hypWord = effectiveHypWords[hypIdx]
      val rasmOk = matchesPhoneticRasm(hypWord, refNorm, qariWord)
      if (!rasmOk) {
        val cappedConf = min(tokenConf, 0.25f)
        effectiveWordConfs[i] = cappedConf
        grades.add(
          WordGrade(
            wordIndexInTurn = i,
            mushafWordPosition = turn.wordStartIdx + i + 1,
            uthmaniWord = uthmani,
            normalizedWord = refNorm,
            status = WordGradeStatus.WORD_ERROR,
            tokenConfidence = cappedConf,
            matchedHypWord = hypWord
          )
        )
      } else {
        rasmCorrectCount++
        val decodedConf = effectiveHypConfs?.getOrElse(hypIdx) { 0f }?.coerceIn(0f, 1f) ?: 0f
        val finalConf = max(tokenConf, decodedConf).coerceIn(0f, 1f)
        effectiveWordConfs[i] = finalConf
        val isFinalWord = i == nRef - 1
        val hasTashkeelErr = findTashkeelMismatch(hypWord, refNorm, qariWord, isFinalWord)
        if (hasTashkeelErr) {
          grades.add(
            WordGrade(
              wordIndexInTurn = i,
              mushafWordPosition = turn.wordStartIdx + i + 1,
              uthmaniWord = uthmani,
              normalizedWord = refNorm,
              status = WordGradeStatus.TASHKEEL_ERROR,
              tokenConfidence = finalConf,
              matchedHypWord = hypWord
            )
          )
        } else {
          tashkeelCleanCount++
          grades.add(
            WordGrade(
              wordIndexInTurn = i,
              mushafWordPosition = turn.wordStartIdx + i + 1,
              uthmaniWord = uthmani,
              normalizedWord = refNorm,
              status = WordGradeStatus.CORRECT,
              tokenConfidence = finalConf,
              matchedHypWord = hypWord
            )
          )
        }
      }
    }

    val sWord = rasmCorrectCount.toDouble() / nRef.toDouble()
    val sTashkeel = if (rasmCorrectCount > 0) {
      tashkeelCleanCount.toDouble() / nRef.toDouble()
    } else {
      0.0
    }
    val hasAnyConfSource = wordConfidences.isNotEmpty() || effectiveHypConfs != null
    val sConf = if (hasAnyConfSource) {
      var sum = 0.0
      for (i in 0 until nRef) {
        sum += effectiveWordConfs[i]
      }
      (sum / nRef.toDouble()).coerceIn(0.0, 1.0)
    } else {
      sWord
    }

    val rawScore = 100.0 * (0.55 * sWord + 0.25 * sTashkeel + 0.20 * sConf)
    val roundedScore = (rawScore * 10.0).roundToInt() / 10.0
    val passed = roundedScore >= passThresholdPercent && sWord >= minWordAccuracy

    return TurnEvaluationResult(
      suraAyah = suraAyah,
      turnIndex = turn.turnIndex,
      totalTurns = turn.totalTurns,
      scorePercent = roundedScore,
      wordAccuracy = sWord,
      tashkeelAccuracy = sTashkeel,
      confidenceScore = sConf,
      passed = passed,
      noSpeechDetected = false,
      decodedTranscript = hypWords.joinToString(" "),
      wordGrades = grades
    )
  }

  /**
   * Computes selective monotonic BPE token posteriors (`exp(logprobs[t, tid])`)
   * grouped into `N` word groups at tokens starting with `"▁"` (`\u2581`).
   */
  fun computeSelectiveMonotonicTokenConfidences(
    turn: TurnSpec,
    logprobs: Array<FloatArray>,
    vocab: Array<String>
  ): FloatArray {
    val nWords = turn.uthmaniWords.size
    if (nWords == 0) return FloatArray(0)
    if (logprobs.isEmpty() || turn.tokenIds.isEmpty()) {
      return FloatArray(nWords) { 0f }
    }

    // Group turn.tokenIds into word groups at tokens starting with "▁"
    val wordTokenGroups = mutableListOf<MutableList<Int>>()
    for (tid in turn.tokenIds) {
      val tokStr = if (tid in vocab.indices) vocab[tid] else ""
      if (tokStr.startsWith('\u2581') || wordTokenGroups.isEmpty()) {
        wordTokenGroups.add(mutableListOf(tid))
      } else {
        wordTokenGroups.last().add(tid)
      }
    }

    // Precompute exp(logprobs[t, tid]) ONLY for unique tids in turn.tokenIds
    val uniqueTids = turn.tokenIds.distinct()
    val numFrames = logprobs.size
    val posteriorsByTid = HashMap<Int, FloatArray>(uniqueTids.size)
    for (tid in uniqueTids) {
      val arr = FloatArray(numFrames)
      for (t in 0 until numFrames) {
        val frame = logprobs[t]
        val lp = if (tid in frame.indices) frame[tid] else -30f
        arr[t] = exp(lp.coerceIn(-30f, 0f))
      }
      posteriorsByTid[tid] = arr
    }

    val confidences = FloatArray(nWords)
    var curF = 0
    val numGroups = wordTokenGroups.size

    for (wIdx in 0 until nWords) {
      val group = if (wIdx < numGroups) wordTokenGroups[wIdx] else wordTokenGroups.lastOrNull()
      if (group.isNullOrEmpty()) {
        confidences[wIdx] = 0f
        continue
      }

      val remainingWords = (nWords - wIdx).coerceAtLeast(1)
      val windowLimit = min(
        numFrames - 1,
        curF + max(12, ((numFrames - curF) * 2) / remainingWords)
      ).coerceAtLeast(curF)

      var tokenProbSum = 0f
      for (tid in group) {
        val post = posteriorsByTid[tid] ?: continue
        var bestP = 0f
        var bestFrame = curF
        val searchEnd = min(numFrames - 1, max(curF, windowLimit))
        for (f in curF..searchEnd) {
          val p = post[f]
          if (p > bestP) {
            bestP = p
            bestFrame = f
          }
        }
        tokenProbSum += bestP
        if (bestP >= 0.08f && bestFrame > curF) {
          curF = min(numFrames - 1, bestFrame)
        }
      }
      confidences[wIdx] = (tokenProbSum / group.size.toFloat()).coerceIn(0f, 1f)
    }

    return confidences
  }

  /**
   * Sequence alignment between reference words and decoded hypothesis words so a skipped
   * word is graded as `MISSING` while subsequent spoken words still align to their true reference index.
   */
  private fun alignReferenceToHypothesis(
    refNormWords: List<String>,
    qariOnnxWords: List<String>,
    hypWords: List<String>
  ): IntArray {
    val n = refNormWords.size
    val m = hypWords.size
    val result = IntArray(n) { -1 }
    if (n == 0 || m == 0) return result

    // DP table: score of aligning ref[0..i-1] with hyp[0..j-1]
    val dp = Array(n + 1) { DoubleArray(m + 1) }
    val choice = Array(n + 1) { IntArray(m + 1) } // 1 = pair(i-1, j-1), 2 = skip ref, 3 = skip hyp

    val gapPenalty = -0.35
    for (i in 1..n) {
      dp[i][0] = i * gapPenalty
      choice[i][0] = 2
    }
    for (j in 1..m) {
      dp[0][j] = j * gapPenalty
      choice[0][j] = 3
    }

    for (i in 1..n) {
      val refW = refNormWords[i - 1]
      val qariW = qariOnnxWords.getOrElse(i - 1) { refW }
      val rr = phoneticRasm(refW)
      val qr = phoneticRasm(qariW)

      for (j in 1..m) {
        val hypW = hypWords[j - 1]
        val hr = phoneticRasm(hypW)
        val sim = max(similarityRatio(rr, hr), similarityRatio(qr, hr))
        val pairGain = if (matchesPhoneticRasm(hypW, refW, qariW)) {
          2.0 + sim
        } else if (sim >= 0.45) {
          0.4 + sim
        } else {
          -0.25
        }

        val scorePair = dp[i - 1][j - 1] + pairGain
        val scoreSkipRef = dp[i - 1][j] + gapPenalty
        val scoreSkipHyp = dp[i][j - 1] + gapPenalty

        if (scorePair >= scoreSkipRef && scorePair >= scoreSkipHyp) {
          dp[i][j] = scorePair
          choice[i][j] = 1
        } else if (scoreSkipRef >= scoreSkipHyp) {
          dp[i][j] = scoreSkipRef
          choice[i][j] = 2
        } else {
          dp[i][j] = scoreSkipHyp
          choice[i][j] = 3
        }
      }
    }

    var i = n
    var j = m
    while (i > 0 && j > 0) {
      when (choice[i][j]) {
        1 -> {
          val refW = refNormWords[i - 1]
          val qariW = qariOnnxWords.getOrElse(i - 1) { refW }
          val hypW = hypWords[j - 1]
          val sim = max(
            similarityRatio(phoneticRasm(refW), phoneticRasm(hypW)),
            similarityRatio(phoneticRasm(qariW), phoneticRasm(hypW))
          )
          // Pair if Rasm matches or if similarity is at least a plausible attempt at the word
          if (matchesPhoneticRasm(hypW, refW, qariW) || sim >= 0.30 || n == m) {
            result[i - 1] = j - 1
          }
          i--
          j--
        }
        2 -> i--
        else -> j--
      }
    }
    return result
  }

  /**
   * Computes `1.0 - (levenshteinDistance(a, b) / max(a.length, b.length))` in `[0.0, 1.0]`.
   */
  fun similarityRatio(a: String, b: String): Double {
    if (a == b) return 1.0
    if (a.isEmpty() || b.isEmpty()) return 0.0
    val dist = levenshteinDistance(a, b)
    val maxLen = max(a.length, b.length).toDouble()
    return (1.0 - dist.toDouble() / maxLen).coerceIn(0.0, 1.0)
  }

  private fun levenshteinDistance(a: String, b: String): Int {
    val n = a.length
    val m = b.length
    var prev = IntArray(m + 1) { it }
    var curr = IntArray(m + 1)
    for (i in 1..n) {
      curr[0] = i
      val ca = a[i - 1]
      for (j in 1..m) {
        val cost = if (ca == b[j - 1]) 0 else 1
        curr[j] = minOf(
          curr[j - 1] + 1,
          prev[j] + 1,
          prev[j - 1] + cost
        )
      }
      val tmp = prev
      prev = curr
      curr = tmp
    }
    return prev[m]
  }
}
