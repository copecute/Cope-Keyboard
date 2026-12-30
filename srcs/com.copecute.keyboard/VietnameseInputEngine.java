package com.copecute.keyboard;

import java.util.HashSet;
import java.util.Set;

/**
 * Stateful-free per-word Vietnamese Telex & VNI processor.
 *
 * Operates on the trailing Vietnamese syllable before the cursor and returns the
 * minimal surrounding-text replacement when a Telex or VNI rule applies.
 */
public final class VietnameseInputEngine
{
  public enum Mode
  {
    TELEX,
    VNI,
    OFF
  }

  public static final class ProcessResult
  {
    public final int deleteBefore;
    public final String commitText;

    public ProcessResult(int deleteBefore, String commitText)
    {
      this.deleteBefore = deleteBefore;
      this.commitText = commitText;
    }
  }

  // Tone indices: 0=none, 1=acute(sắc), 2=grave(huyền), 3=hook(hỏi), 4=tilde(ngã), 5=dot(nặng)
  private static final int TONE_NONE = 0;
  private static final int TONE_ACUTE = 1;
  private static final int TONE_GRAVE = 2;
  private static final int TONE_HOOK = 3;
  private static final int TONE_TILDE = 4;
  private static final int TONE_DOT = 5;

  // Vowel shape indices (12 base Vietnamese vowels)
  private static final int V_A = 0;
  private static final int V_A_BREVE = 1;   // ă
  private static final int V_A_CIRC = 2;    // â
  private static final int V_E = 3;
  private static final int V_E_CIRC = 4;    // ê
  private static final int V_I = 5;
  private static final int V_O = 6;
  private static final int V_O_CIRC = 7;    // ô
  private static final int V_O_HORN = 8;    // ơ
  private static final int V_U = 9;
  private static final int V_U_HORN = 10;   // ư
  private static final int V_Y = 11;

  private static final char[][] VOWEL_TABLE_LOWER = {
    {'a', 'á', 'à', 'ả', 'ã', 'ạ'},
    {'ă', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ'},
    {'â', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ'},
    {'e', 'é', 'è', 'ẻ', 'ẽ', 'ẹ'},
    {'ê', 'ế', 'ề', 'ể', 'ễ', 'ệ'},
    {'i', 'í', 'ì', 'ỉ', 'ĩ', 'ị'},
    {'o', 'ó', 'ò', 'ỏ', 'õ', 'ọ'},
    {'ô', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ'},
    {'ơ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ'},
    {'u', 'ú', 'ù', 'ủ', 'ũ', 'ụ'},
    {'ư', 'ứ', 'ừ', 'ử', 'ữ', 'ự'},
    {'y', 'ý', 'ỳ', 'ỷ', 'ỹ', 'ỵ'},
  };

  private static final char[][] VOWEL_TABLE_UPPER = {
    {'A', 'Á', 'À', 'Ả', 'Ã', 'Ạ'},
    {'Ă', 'Ắ', 'Ằ', 'Ẳ', 'Ẵ', 'Ặ'},
    {'Â', 'Ấ', 'Ầ', 'Ẩ', 'Ẫ', 'Ậ'},
    {'E', 'É', 'È', 'Ẻ', 'Ẽ', 'Ẹ'},
    {'Ê', 'Ế', 'Ề', 'Ể', 'Ễ', 'Ệ'},
    {'I', 'Í', 'Ì', 'Ỉ', 'Ĩ', 'Ị'},
    {'O', 'Ó', 'Ò', 'Ỏ', 'Õ', 'Ọ'},
    {'Ô', 'Ố', 'Ồ', 'Ổ', 'Ỗ', 'Ộ'},
    {'Ơ', 'Ớ', 'Ờ', 'Ở', 'Ỡ', 'Ợ'},
    {'U', 'Ú', 'Ù', 'Ủ', 'Ũ', 'Ụ'},
    {'Ư', 'Ứ', 'Ừ', 'Ử', 'Ữ', 'Ự'},
    {'Y', 'Ý', 'Ỳ', 'Ỷ', 'Ỹ', 'Ỵ'},
  };

  // Tracks syllable snapshot and character indices created from standalone 'w' -> 'ư'
  // so pressing 'w' again reverts to 'w' rather than 'uw'.
  private String _trackedWord = "";
  private final Set<Integer> _standaloneWIndices = new HashSet<Integer>();
  private boolean _modernTone = true;
  private boolean _freeTone = true;
  private boolean _allowFjzw = false;

  public void reset()
  {
    _trackedWord = "";
    _standaloneWIndices.clear();
  }

  /**
   * Process a single typed character against the text before the cursor.
   * Returns [null] if no special replacement is needed (caller should insert [ch] normally).
   */
  public ProcessResult processChar(char ch, String textBeforeCursor, Mode mode)
  {
    return processChar(ch, textBeforeCursor, mode, true, true, false);
  }

  public ProcessResult processChar(
      char ch, String textBeforeCursor, Mode mode,
      boolean modernTone, boolean freeTone, boolean allowFjzw)
  {
    _modernTone = modernTone;
    _freeTone = freeTone;
    _allowFjzw = allowFjzw;
    if (mode == null || mode == Mode.OFF)
    {
      reset();
      return null;
    }

    String safeBefore = (textBeforeCursor == null) ? "" : textBeforeCursor;
    String syl = extractTrailingSyllable(safeBefore);
    if (!syl.equals(_trackedWord))
    {
      _standaloneWIndices.clear();
    }

    String newSyl = null;
    if (mode == Mode.TELEX)
      newSyl = processTelex(ch, syl);
    else if (mode == Mode.VNI)
      newSyl = processVni(ch, syl);

    if (newSyl == null)
    {
      // Normal insertion of [ch]: update tracked word for next keystroke.
      if (isVietnameseLetter(ch))
        _trackedWord = syl + ch;
      else
        reset();
      return null;
    }

    _trackedWord = newSyl;
    int common = 0;
    int minLen = Math.min(syl.length(), newSyl.length());
    while (common < minLen && syl.charAt(common) == newSyl.charAt(common))
      common++;

    int deleteBefore = syl.length() - common;
    String commitText = newSyl.substring(common);
    return new ProcessResult(deleteBefore, commitText);
  }

  private String processTelex(char ch, String syl)
  {
    char lower = Character.toLowerCase(ch);
    SyllableParts parts = parseSyllable(syl);

    // 1. 'w' only modifies existing vowels (aw->ă, ow->ơ, uw->ư, uow->ươ);
    // standalone 'w' stays 'w'.
    if (lower == 'w')
    {
      if (parts.vowelCount == 0 || !isValidCoda(parts.coda)
          || !isValidOnsetForVowel(syl, parts))
        return null;
      return applyTelexW(ch, syl, parts);
    }

    // 2. 'd' -> 'đ' (at onset index 0)
    if (lower == 'd')
    {
      return applyBarD(ch, syl, parts);
    }

    // 3. Circumflex vowels: aa -> â, ee -> ê, oo -> ô
    if (lower == 'a' || lower == 'e' || lower == 'o')
    {
      if (parts.vowelCount > 0 && isValidCoda(parts.coda)
          && isValidOnsetForVowel(syl, parts))
      {
        String res = applyTelexCircumflex(ch, lower, syl, parts);
        if (res != null)
          return res;
      }
    }

    // 4. Tone marks: s, f, r, x, j, z
    int tone = telexToneOf(lower);
    if (tone != -1)
    {
      if (parts.vowelCount > 0 && isValidCoda(parts.coda)
          && (_freeTone || parts.coda.isEmpty())
          && isValidOnsetForVowel(syl, parts))
      {
        String res = applyTone(ch, tone, syl, parts);
        if (res != null)
          return res;
      }
    }

    // 5. Normal letter: if typing a coda letter after a toned multi-vowel cluster,
    // re-normalize tone placement (e.g. "muá" + "n" -> "muán", "hoà" + "n" -> "hoàn").
    if (isPotentialCodaChar(lower) && parts.vowelCount > 0)
    {
      String candidate = syl + ch;
      SyllableParts nextParts = parseSyllable(candidate);
      if (nextParts.vowelCount > 0 && isValidCoda(nextParts.coda))
      {
        String normalized = renormalizeTone(candidate, nextParts);
        if (!normalized.equals(candidate))
          return normalized;
      }
    }

    return null;
  }

  private String processVni(char ch, String syl)
  {
    SyllableParts parts = parseSyllable(syl);

    // 1. Tone marks: 1..5, 0 (remove)
    int tone = vniToneOf(ch);
    if (tone != -1)
    {
      if (parts.vowelCount > 0 && isValidCoda(parts.coda)
          && (_freeTone || parts.coda.isEmpty())
          && isValidOnsetForVowel(syl, parts))
        return applyTone(ch, tone, syl, parts);
      return null;
    }

    // 2. Circumflex (6: a->â, e->ê, o->ô)
    if (ch == '6')
    {
      if (parts.vowelCount > 0 && isValidCoda(parts.coda)
          && isValidOnsetForVowel(syl, parts))
        return applyVniCircumflex(ch, syl, parts);
      return null;
    }

    // 3. Horn (7: o->ơ, u->ư, uo->ươ)
    if (ch == '7')
    {
      if (parts.vowelCount > 0 && isValidCoda(parts.coda)
          && isValidOnsetForVowel(syl, parts))
        return applyVniHorn(ch, syl, parts);
      return null;
    }

    // 4. Breve (8: a->ă)
    if (ch == '8')
    {
      if (parts.vowelCount > 0 && isValidCoda(parts.coda)
          && isValidOnsetForVowel(syl, parts))
        return applyVniBreve(ch, syl, parts);
      return null;
    }

    // 5. Bar (9: d->đ)
    if (ch == '9')
    {
      return applyBarD(ch, syl, parts);
    }

    // 6. Coda letter re-normalization (e.g. "mua1" -> "múa", + "n" -> "muán")
    char lower = Character.toLowerCase(ch);
    if (isPotentialCodaChar(lower) && parts.vowelCount > 0)
    {
      String candidate = syl + ch;
      SyllableParts nextParts = parseSyllable(candidate);
      if (nextParts.vowelCount > 0 && isValidCoda(nextParts.coda))
      {
        String normalized = renormalizeTone(candidate, nextParts);
        if (!normalized.equals(candidate))
          return normalized;
      }
    }

    return null;
  }

  private String applyTelexW(char rawCh, String syl, SyllableParts parts)
  {
    char[] chars = syl.toCharArray();
    // Check undo cases first: ươ, or (ư / ơ / ă) when not completing ưo -> ươ
    int uoHornIdx = findUoPair(chars, parts, V_U_HORN, V_O_HORN);
    if (uoHornIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[uoHornIdx] = makeVowel(V_U, TONE_NONE, Character.isUpperCase(chars[uoHornIdx]));
      chars[uoHornIdx + 1] = makeVowel(V_O, TONE_NONE, Character.isUpperCase(chars[uoHornIdx + 1]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      _standaloneWIndices.remove(uoHornIdx);
      return new String(chars) + rawCh;
    }

    // Complete "ưo" -> "ươ" or "uơ" -> "ươ" before considering undo of single ư/ơ
    int uHornPlainOIdx = findUoPair(chars, parts, V_U_HORN, V_O);
    if (uHornPlainOIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[uHornPlainOIdx + 1] = makeVowel(V_O_HORN, TONE_NONE, Character.isUpperCase(chars[uHornPlainOIdx + 1]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }
    int plainUOHornIdx = findUoPair(chars, parts, V_U, V_O_HORN);
    if (plainUOHornIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[plainUOHornIdx] = makeVowel(V_U_HORN, TONE_NONE, Character.isUpperCase(chars[plainUOHornIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }

    int existingIdx = findLastVowelOfShapes(chars, parts, V_U_HORN, V_O_HORN, V_A_BREVE);
    if (existingIdx >= 0)
    {
      int shape = vowelShape(chars[existingIdx]);
      if (shape == V_U_HORN && _standaloneWIndices.remove(existingIdx))
      {
        // Standalone 'w' -> 'ư', pressed 'w' again -> revert to 'w' (preserving original case).
        boolean wasUpper = Character.isUpperCase(chars[existingIdx]);
        chars[existingIdx] = wasUpper ? 'W' : 'w';
        // Strip any tone if it was placed on this standalone 'ư' (since 'w' cannot carry tone).
        return new String(chars);
      }
      int tone = extractClusterTone(chars, parts);
      int revertedShape = (shape == V_U_HORN) ? V_U : (shape == V_O_HORN) ? V_O : V_A;
      chars[existingIdx] = makeVowel(revertedShape, TONE_NONE, Character.isUpperCase(chars[existingIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars) + rawCh;
    }

    // Apply horn/breve
    // Case A: uo -> ươ
    int plainUoIdx = findUoPair(chars, parts, V_U, V_O);
    if (plainUoIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[plainUoIdx] = makeVowel(V_U_HORN, TONE_NONE, Character.isUpperCase(chars[plainUoIdx]));
      chars[plainUoIdx + 1] = makeVowel(V_O_HORN, TONE_NONE, Character.isUpperCase(chars[plainUoIdx + 1]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }

    // Case B: ua (not qu) -> ưa (e.g. "muaw" -> "mưa")
    int uaIdx = findVowelPair(chars, parts, V_U, V_A);
    if (uaIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[uaIdx] = makeVowel(V_U_HORN, TONE_NONE, Character.isUpperCase(chars[uaIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }

    // Case C: single modifiable vowel among a/â, o/ô, u (last one)
    int targetIdx = findLastVowelOfShapes(chars, parts, V_A, V_A_CIRC, V_O, V_O_CIRC, V_U);
    if (targetIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      int curShape = vowelShape(chars[targetIdx]);
      int nextShape;
      if (curShape == V_A || curShape == V_A_CIRC) nextShape = V_A_BREVE;
      else if (curShape == V_O || curShape == V_O_CIRC) nextShape = V_O_HORN;
      else nextShape = V_U_HORN;
      chars[targetIdx] = makeVowel(nextShape, TONE_NONE, Character.isUpperCase(chars[targetIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }

    return null;
  }

  private String applyTelexCircumflex(char rawCh, char lower, String syl, SyllableParts parts)
  {
    char[] chars = syl.toCharArray();
    int circumflexShape = (lower == 'a') ? V_A_CIRC : (lower == 'e') ? V_E_CIRC : V_O_CIRC;
    int plainShape = (lower == 'a') ? V_A : (lower == 'e') ? V_E : V_O;
    int altShape = (lower == 'a') ? V_A_BREVE : (lower == 'o') ? V_O_HORN : -1;

    // Undo if already circumflex
    int existingCirc = findLastVowelOfShapes(chars, parts, circumflexShape);
    if (existingCirc >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[existingCirc] = makeVowel(plainShape, TONE_NONE, Character.isUpperCase(chars[existingCirc]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars) + rawCh;
    }

    // Apply circumflex to matching plain or alt vowel
    int targetIdx = (altShape != -1)
        ? findLastVowelOfShapes(chars, parts, plainShape, altShape)
        : findLastVowelOfShapes(chars, parts, plainShape);
    if (targetIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[targetIdx] = makeVowel(circumflexShape, TONE_NONE, Character.isUpperCase(chars[targetIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }

    return null;
  }

  private String applyVniCircumflex(char rawCh, String syl, SyllableParts parts)
  {
    char[] chars = syl.toCharArray();
    int existingCirc = findLastVowelOfShapes(chars, parts, V_A_CIRC, V_E_CIRC, V_O_CIRC);
    if (existingCirc >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      int shape = vowelShape(chars[existingCirc]);
      int reverted = (shape == V_A_CIRC) ? V_A : (shape == V_E_CIRC) ? V_E : V_O;
      chars[existingCirc] = makeVowel(reverted, TONE_NONE, Character.isUpperCase(chars[existingCirc]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars) + rawCh;
    }

    int targetIdx = findLastVowelOfShapes(chars, parts, V_A, V_A_BREVE, V_E, V_O, V_O_HORN);
    if (targetIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      int shape = vowelShape(chars[targetIdx]);
      int circ = (shape == V_A || shape == V_A_BREVE) ? V_A_CIRC
          : (shape == V_E) ? V_E_CIRC : V_O_CIRC;
      chars[targetIdx] = makeVowel(circ, TONE_NONE, Character.isUpperCase(chars[targetIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }
    return null;
  }

  private String applyVniHorn(char rawCh, String syl, SyllableParts parts)
  {
    char[] chars = syl.toCharArray();
    int uoHornIdx = findUoPair(chars, parts, V_U_HORN, V_O_HORN);
    if (uoHornIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[uoHornIdx] = makeVowel(V_U, TONE_NONE, Character.isUpperCase(chars[uoHornIdx]));
      chars[uoHornIdx + 1] = makeVowel(V_O, TONE_NONE, Character.isUpperCase(chars[uoHornIdx + 1]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars) + rawCh;
    }

    int uHornPlainOIdx = findUoPair(chars, parts, V_U_HORN, V_O);
    if (uHornPlainOIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[uHornPlainOIdx + 1] = makeVowel(V_O_HORN, TONE_NONE, Character.isUpperCase(chars[uHornPlainOIdx + 1]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }
    int plainUOHornIdx = findUoPair(chars, parts, V_U, V_O_HORN);
    if (plainUOHornIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[plainUOHornIdx] = makeVowel(V_U_HORN, TONE_NONE, Character.isUpperCase(chars[plainUOHornIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }

    int existingHorn = findLastVowelOfShapes(chars, parts, V_U_HORN, V_O_HORN);
    if (existingHorn >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      int reverted = (vowelShape(chars[existingHorn]) == V_U_HORN) ? V_U : V_O;
      chars[existingHorn] = makeVowel(reverted, TONE_NONE, Character.isUpperCase(chars[existingHorn]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars) + rawCh;
    }

    int plainUoIdx = findUoPair(chars, parts, V_U, V_O);
    if (plainUoIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[plainUoIdx] = makeVowel(V_U_HORN, TONE_NONE, Character.isUpperCase(chars[plainUoIdx]));
      chars[plainUoIdx + 1] = makeVowel(V_O_HORN, TONE_NONE, Character.isUpperCase(chars[plainUoIdx + 1]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }

    int uaIdx = findVowelPair(chars, parts, V_U, V_A);
    if (uaIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[uaIdx] = makeVowel(V_U_HORN, TONE_NONE, Character.isUpperCase(chars[uaIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }

    int targetIdx = findLastVowelOfShapes(chars, parts, V_O, V_O_CIRC, V_U);
    if (targetIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      int shape = vowelShape(chars[targetIdx]);
      int horn = (shape == V_U) ? V_U_HORN : V_O_HORN;
      chars[targetIdx] = makeVowel(horn, TONE_NONE, Character.isUpperCase(chars[targetIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }
    return null;
  }

  private String applyVniBreve(char rawCh, String syl, SyllableParts parts)
  {
    char[] chars = syl.toCharArray();
    int existingBreve = findLastVowelOfShapes(chars, parts, V_A_BREVE);
    if (existingBreve >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[existingBreve] = makeVowel(V_A, TONE_NONE, Character.isUpperCase(chars[existingBreve]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars) + rawCh;
    }

    int targetIdx = findLastVowelOfShapes(chars, parts, V_A, V_A_CIRC);
    if (targetIdx >= 0)
    {
      int tone = extractClusterTone(chars, parts);
      chars[targetIdx] = makeVowel(V_A_BREVE, TONE_NONE, Character.isUpperCase(chars[targetIdx]));
      if (tone != TONE_NONE)
        placeToneOnCluster(chars, parts, tone);
      return new String(chars);
    }
    return null;
  }

  private String applyBarD(char rawCh, String syl, SyllableParts parts)
  {
    if (syl.isEmpty())
      return null;
    char first = syl.charAt(0);
    if (first != 'd' && first != 'D' && first != 'đ' && first != 'Đ')
      return null;
    // Only allow d->đ when remaining letters form a valid Vietnamese syllable or short abbr (đc, đg)
    String afterD = syl.substring(1);
    boolean validAfterD = isValidAfterD(afterD, parts);
    if (!validAfterD)
      return null;

    char[] chars = syl.toCharArray();
    if (first == 'd' || first == 'D')
    {
      chars[0] = (first == 'D') ? 'Đ' : 'đ';
      return new String(chars);
    }
    else
    {
      chars[0] = (first == 'Đ') ? 'D' : 'd';
      return new String(chars) + rawCh;
    }
  }

  private boolean isValidAfterD(String afterD, SyllableParts parts)
  {
    if (afterD.isEmpty())
      return true;
    if (parts.vowelCount > 0)
      return parts.vowelStart == 1 && isValidCoda(parts.coda);
    String lower = afterD.toLowerCase();
    return lower.equals("c") || lower.equals("g") || lower.equals("m")
        || lower.equals("n") || lower.equals("ng");
  }

  private String applyTone(char rawCh, int requestedTone, String syl, SyllableParts parts)
  {
    char[] chars = syl.toCharArray();
    int existingTone = extractClusterTone(chars, parts);

    if (requestedTone == TONE_NONE)
    {
      if (existingTone == TONE_NONE)
        return null;
      return new String(chars);
    }

    if (existingTone == requestedTone)
    {
      // Double-press same tone key removes tone and outputs literal key.
      return new String(chars) + rawCh;
    }

    placeToneOnCluster(chars, parts, requestedTone, _modernTone);
    return new String(chars);
  }

  private String renormalizeTone(String syl, SyllableParts parts)
  {
    char[] chars = syl.toCharArray();
    int existingTone = extractClusterTone(chars, parts);
    if (existingTone == TONE_NONE)
      return syl;
    placeToneOnCluster(chars, parts, existingTone, _modernTone);
    return new String(chars);
  }

  /**
   * Remove tone from all vowels in the syllable's vowel cluster and return the
   * tone that was found (or TONE_NONE).
   */
  private static int extractClusterTone(char[] chars, SyllableParts parts)
  {
    int found = TONE_NONE;
    for (int i = parts.vowelStart; i < parts.vowelEnd; i++)
    {
      int t = vowelTone(chars[i]);
      if (t != TONE_NONE)
      {
        found = t;
        chars[i] = makeVowel(vowelShape(chars[i]), TONE_NONE, Character.isUpperCase(chars[i]));
      }
    }
    return found;
  }

  /**
   * Choose the target vowel in the cluster according to standard Vietnamese tone
   * placement rules and apply [tone].
   */
  private void placeToneOnCluster(char[] chars, SyllableParts parts, int tone)
  {
    placeToneOnCluster(chars, parts, tone, _modernTone);
  }

  private static void placeToneOnCluster(
      char[] chars, SyllableParts parts, int tone, boolean modernTone)
  {
    if (parts.vowelCount <= 0 || tone == TONE_NONE)
      return;

    int targetIdx;
    if (parts.vowelCount == 1)
    {
      targetIdx = parts.vowelStart;
    }
    else
    {
      // 1. Prefer vowels with circumflex/breve/horn (ă, â, ê, ô, ơ, ư).
      // For "ươ", prefer 'ơ'.
      int markedIdx = -1;
      for (int i = parts.vowelStart; i < parts.vowelEnd; i++)
      {
        int shape = vowelShape(chars[i]);
        if (shape == V_O_HORN)
        {
          markedIdx = i;
          break;
        }
        if (hasDiacriticShape(shape))
          markedIdx = i;
      }

      if (markedIdx != -1)
      {
        targetIdx = markedIdx;
      }
      else if (parts.vowelCount >= 3)
      {
        // Triphthong without diacritics (oai, oay, uyu...): middle vowel.
        targetIdx = parts.vowelStart + 1;
      }
      else
      {
        // Two plain vowels
        if (!parts.coda.isEmpty())
        {
          // Closed syllable (toán, hoàn, loét, huỳnh): 2nd vowel
          targetIdx = parts.vowelStart + 1;
        }
        else
        {
          // Open syllable: modernTone (oà, uý) puts tone on 2nd vowel for oa, oe, uy;
          // classic style (òa, úy) puts tone on 1st vowel.
          int s0 = vowelShape(chars[parts.vowelStart]);
          int s1 = vowelShape(chars[parts.vowelStart + 1]);
          if (modernTone && ((s0 == V_O && (s1 == V_A || s1 == V_E)) || (s0 == V_U && s1 == V_Y)))
            targetIdx = parts.vowelStart + 1;
          else
            targetIdx = parts.vowelStart;
        }
      }
    }

    chars[targetIdx] = makeVowel(
        vowelShape(chars[targetIdx]),
        tone,
        Character.isUpperCase(chars[targetIdx]));
  }

  private static boolean hasDiacriticShape(int shape)
  {
    return shape == V_A_BREVE || shape == V_A_CIRC || shape == V_E_CIRC
        || shape == V_O_CIRC || shape == V_O_HORN || shape == V_U_HORN;
  }

  private static int findUoPair(char[] chars, SyllableParts parts, int uShape, int oShape)
  {
    return findVowelPair(chars, parts, uShape, oShape);
  }

  private static int findVowelPair(char[] chars, SyllableParts parts, int firstShape, int secondShape)
  {
    for (int i = parts.vowelStart; i + 1 < parts.vowelEnd; i++)
    {
      if (vowelShape(chars[i]) == firstShape && vowelShape(chars[i + 1]) == secondShape)
        return i;
    }
    return -1;
  }

  private static int findLastVowelOfShapes(char[] chars, SyllableParts parts, int... shapes)
  {
    for (int i = parts.vowelEnd - 1; i >= parts.vowelStart; i--)
    {
      int s = vowelShape(chars[i]);
      for (int target : shapes)
        if (s == target)
          return i;
    }
    return -1;
  }

  private static final class SyllableParts
  {
    final int vowelStart;
    final int vowelEnd;
    final int vowelCount;
    final String coda;

    SyllableParts(int vowelStart, int vowelEnd, String coda)
    {
      this.vowelStart = vowelStart;
      this.vowelEnd = vowelEnd;
      this.vowelCount = Math.max(0, vowelEnd - vowelStart);
      this.coda = coda;
    }
  }

  private static SyllableParts parseSyllable(String syl)
  {
    int len = syl.length();
    int firstV = -1;
    for (int i = 0; i < len; i++)
    {
      if (isVowel(syl.charAt(i)))
      {
        firstV = i;
        break;
      }
    }
    if (firstV == -1)
      return new SyllableParts(len, len, "");

    int vowelStart = firstV;
    // Handle "qu" onset when followed by another vowel (e.g. qua, quê, quý)
    if (firstV > 0 && Character.toLowerCase(syl.charAt(firstV - 1)) == 'q'
        && vowelShape(syl.charAt(firstV)) == V_U)
    {
      if (firstV + 1 < len && isVowel(syl.charAt(firstV + 1)))
        vowelStart = firstV + 1;
      else
        return new SyllableParts(len, len, "");
    }
    // Handle "gi" onset when followed by another vowel (e.g. gia, giờ, giữ, giường)
    else if (firstV > 0 && Character.toLowerCase(syl.charAt(firstV - 1)) == 'g'
        && vowelShape(syl.charAt(firstV)) == V_I
        && firstV + 1 < len && isVowel(syl.charAt(firstV + 1)))
    {
      vowelStart = firstV + 1;
    }

    int vowelEnd = vowelStart;
    while (vowelEnd < len && isVowel(syl.charAt(vowelEnd)))
      vowelEnd++;

    String coda = syl.substring(vowelEnd);
    return new SyllableParts(vowelStart, vowelEnd, coda);
  }

  private static boolean endsWithQu(String syl)
  {
    int len = syl.length();
    if (len < 2)
      return false;
    return Character.toLowerCase(syl.charAt(len - 2)) == 'q'
        && vowelShape(syl.charAt(len - 1)) == V_U;
  }

  /**
   * Unikey-style onset + vowel compatibility check (ported from x-unikey isValidCV).
   * Prevents non-Vietnamese consonant clusters (e.g. "fr", "st", "bl", "gl", "w", "j", "z")
   * and invalid combinations ("k" + a/o/u, "gh"/"ngh" + a/o/u) from being mangled.
   */
  private boolean isValidOnsetForVowel(String syl, SyllableParts parts)
  {
    if (parts.vowelStart <= 0)
      return true;
    String onset = syl.substring(0, parts.vowelStart).toLowerCase();
    if (onset.equals("qu") || onset.equals("gi"))
      return true;
    if (_allowFjzw && (onset.equals("f") || onset.equals("j")
        || onset.equals("w") || onset.equals("z")))
      return true;
    boolean validOnset = onset.equals("b") || onset.equals("c") || onset.equals("ch")
        || onset.equals("d") || onset.equals("đ") || onset.equals("g")
        || onset.equals("gh") || onset.equals("h") || onset.equals("k")
        || onset.equals("kh") || onset.equals("l") || onset.equals("m")
        || onset.equals("n") || onset.equals("ng") || onset.equals("ngh")
        || onset.equals("nh") || onset.equals("p") || onset.equals("ph")
        || onset.equals("r") || onset.equals("s") || onset.equals("t")
        || onset.equals("th") || onset.equals("tr") || onset.equals("v")
        || onset.equals("x");
    if (!validOnset)
      return false;

    int firstVowelShape = vowelShape(syl.charAt(parts.vowelStart));
    if (onset.equals("k") || onset.equals("gh") || onset.equals("ngh"))
    {
      return firstVowelShape == V_E || firstVowelShape == V_E_CIRC
          || firstVowelShape == V_I || firstVowelShape == V_Y;
    }
    return true;
  }

  private static boolean isValidCoda(String coda)
  {
    if (coda.isEmpty())
      return true;
    String l = coda.toLowerCase();
    return l.equals("c") || l.equals("ch") || l.equals("m")
        || l.equals("n") || l.equals("ng") || l.equals("nh")
        || l.equals("p") || l.equals("t");
  }

  private static boolean isPotentialCodaChar(char lower)
  {
    return lower == 'c' || lower == 'h' || lower == 'm'
        || lower == 'n' || lower == 'g' || lower == 'p' || lower == 't';
  }

  private static int telexToneOf(char lower)
  {
    switch (lower)
    {
      case 's': return TONE_ACUTE;
      case 'f': return TONE_GRAVE;
      case 'r': return TONE_HOOK;
      case 'x': return TONE_TILDE;
      case 'j': return TONE_DOT;
      case 'z': return TONE_NONE;
      default: return -1;
    }
  }

  private static int vniToneOf(char ch)
  {
    switch (ch)
    {
      case '1': return TONE_ACUTE;
      case '2': return TONE_GRAVE;
      case '3': return TONE_HOOK;
      case '4': return TONE_TILDE;
      case '5': return TONE_DOT;
      case '0': return TONE_NONE;
      default: return -1;
    }
  }

  public static String extractTrailingSyllable(String text)
  {
    int end = text.length();
    int start = end;
    while (start > 0 && isVietnameseLetter(text.charAt(start - 1)))
      start--;
    return text.substring(start, end);
  }

  public static boolean isVietnameseLetter(char c)
  {
    if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == 'đ' || c == 'Đ')
      return true;
    return isVowel(c);
  }

  private static boolean isVowel(char c)
  {
    return vowelShape(c) != -1;
  }

  private static int vowelShape(char c)
  {
    for (int s = 0; s < VOWEL_TABLE_LOWER.length; s++)
    {
      for (int t = 0; t < 6; t++)
      {
        if (VOWEL_TABLE_LOWER[s][t] == c || VOWEL_TABLE_UPPER[s][t] == c)
          return s;
      }
    }
    return -1;
  }

  private static int vowelTone(char c)
  {
    for (int s = 0; s < VOWEL_TABLE_LOWER.length; s++)
    {
      for (int t = 0; t < 6; t++)
      {
        if (VOWEL_TABLE_LOWER[s][t] == c || VOWEL_TABLE_UPPER[s][t] == c)
          return t;
      }
    }
    return TONE_NONE;
  }

  private static char makeVowel(int shape, int tone, boolean upper)
  {
    return upper ? VOWEL_TABLE_UPPER[shape][tone] : VOWEL_TABLE_LOWER[shape][tone];
  }
}
