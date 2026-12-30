package com.copecute.keyboard;

import com.copecute.keyboard.suggestions.KeyboardTypoScorer;
import java.io.File;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class KeyboardTypoScorerTest
{
  @Test
  public void adjacentKeyTypoScoresLowerThanDistantKey()
  {
    Map<Character, float[]> coords = new java.util.HashMap<Character, float[]>();
    // Simplified QWERTY row 0: q w e r t y u i o p
    String row0 = "qwertyuiop";
    for (int i = 0; i < row0.length(); i++)
      coords.put(row0.charAt(i), new float[]{ i + 0.5f, 0.5f });
    String row1 = "asdfghjkl";
    for (int i = 0; i < row1.length(); i++)
      coords.put(row1.charAt(i), new float[]{ i + 0.8f, 1.5f });

    double hrlloToHello = KeyboardTypoScorer.damerauLevenshtein("hrllo", "hello", coords);
    double hxlloToHello = KeyboardTypoScorer.damerauLevenshtein("hxllo", "hello", coords);
    assertTrue("r->e (adjacent) should cost less than x->e (distant)",
        hrlloToHello < hxlloToHello);

    double transposeCost = KeyboardTypoScorer.damerauLevenshtein("ehllo", "hello", coords);
    assertTrue("Transposition should cost less than 1.0", transposeCost < 1.0);
  }
}
