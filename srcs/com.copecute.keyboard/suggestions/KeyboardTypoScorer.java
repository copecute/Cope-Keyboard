package com.copecute.keyboard.suggestions;

import com.copecute.keyboard.KeyboardData;
import com.copecute.keyboard.KeyValue;
import java.util.HashMap;
import java.util.Map;

/**
 * Spatial keyboard-coordinate Damerau-Levenshtein scorer.
 * Computes edit costs using actual key (x, y) center coordinates from the
 * active [KeyboardData] layout so adjacent-key typos (e.g. "hrllo" -> "hello")
 * rank higher than distant-key substitutions.
 */
public final class KeyboardTypoScorer
{
  private static final double TRANSPOSE_COST = 0.55;
  private static final double INSERT_DELETE_COST = 0.90;

  private KeyboardTypoScorer() {}

  public static Map<Character, float[]> extractKeyCoordinates(KeyboardData layout)
  {
    Map<Character, float[]> coords = new HashMap<Character, float[]>();
    if (layout == null || layout.rows == null)
      return coords;
    float y = 0f;
    for (KeyboardData.Row row : layout.rows)
    {
      y += row.shift;
      float x = 0f;
      float cy = y + row.height * 0.5f;
      for (KeyboardData.Key k : row.keys)
      {
        x += k.shift;
        float cx = x + k.width * 0.5f;
        if (k.keys != null)
        {
          for (int i = 0; i < k.keys.length; i++)
          {
            KeyValue kv = k.keys[i];
            if (kv != null && kv.getKind() == KeyValue.Kind.Char)
            {
              char ch = Character.toLowerCase(kv.getChar());
              if (!coords.containsKey(ch))
                coords.put(ch, new float[]{ cx, cy });
            }
          }
        }
        x += k.width;
      }
      y += row.height;
    }
    return coords;
  }

  public static double substitutionCost(
      char a, char b, Map<Character, float[]> coords)
  {
    char la = Character.toLowerCase(a);
    char lb = Character.toLowerCase(b);
    if (la == lb)
      return 0.0;
    if (coords != null)
    {
      float[] ca = coords.get(la);
      float[] cb = coords.get(lb);
      if (ca != null && cb != null)
      {
        double dist = Math.hypot(ca[0] - cb[0], ca[1] - cb[1]);
        return Math.min(1.0, 0.25 + 0.35 * dist);
      }
    }
    return 1.0;
  }

  public static double damerauLevenshtein(
      String typed, String candidate, Map<Character, float[]> coords)
  {
    if (typed == null || candidate == null)
      return 100.0;
    String s = typed.toLowerCase();
    String t = candidate.toLowerCase();
    int n = s.length();
    int m = t.length();
    if (n == 0) return m * INSERT_DELETE_COST;
    if (m == 0) return n * INSERT_DELETE_COST;

    double[][] d = new double[n + 1][m + 1];
    for (int i = 0; i <= n; i++) d[i][0] = i * INSERT_DELETE_COST;
    for (int j = 0; j <= m; j++) d[0][j] = j * INSERT_DELETE_COST;

    for (int i = 1; i <= n; i++)
    {
      char si = s.charAt(i - 1);
      for (int j = 1; j <= m; j++)
      {
        char tj = t.charAt(j - 1);
        double sub = d[i - 1][j - 1] + substitutionCost(si, tj, coords);
        double del = d[i - 1][j] + INSERT_DELETE_COST;
        double ins = d[i][j - 1] + INSERT_DELETE_COST;
        double best = Math.min(sub, Math.min(del, ins));
        if (i > 1 && j > 1
            && si == t.charAt(j - 2)
            && s.charAt(i - 2) == tj)
        {
          best = Math.min(best, d[i - 2][j - 2] + TRANSPOSE_COST);
        }
        d[i][j] = best;
      }
    }
    return d[n][m];
  }
}
