package com.copecute.keyboard;

import org.junit.Test;
import static org.junit.Assert.*;

public class VietnameseInputEngineTest
{
  private String typeWord(String keys, VietnameseInputEngine.Mode mode)
  {
    VietnameseInputEngine engine = new VietnameseInputEngine();
    StringBuilder buf = new StringBuilder();
    for (int i = 0; i < keys.length(); i++)
    {
      char c = keys.charAt(i);
      VietnameseInputEngine.ProcessResult res = engine.processChar(c, buf.toString(), mode);
      if (res == null)
      {
        buf.append(c);
      }
      else
      {
        int start = Math.max(0, buf.length() - res.deleteBefore);
        buf.delete(start, buf.length());
        buf.append(res.commitText);
      }
    }
    return buf.toString();
  }

  @Test
  public void telexBasicWords()
  {
    VietnameseInputEngine.Mode m = VietnameseInputEngine.Mode.TELEX;
    assertEquals("tiếng", typeWord("tieengs", m));
    assertEquals("việt", typeWord("vieetj", m));
    assertEquals("được", typeWord("dduowcj", m));
    assertEquals("được", typeWord("duowcjd", m));
    assertEquals("được", typeWord("duocwjd", m));
    assertEquals("trường", typeWord("truowngf", m));
    assertEquals("trường", typeWord("truwowngf", m));
    assertEquals("trường", typeWord("truongwf", m));
    assertEquals("trường", typeWord("truofngw", m));
    assertEquals("người", typeWord("nguowif", m));
    assertEquals("người", typeWord("nguoiwf", m));
    assertEquals("ăn", typeWord("awn", m));
    assertEquals("mưa", typeWord("muwa", m));
    assertEquals("mưa", typeWord("muaw", m));
    assertEquals("hoà", typeWord("hoaf", m));
    assertEquals("hoàn", typeWord("hoanf", m));
    assertEquals("hoàn", typeWord("hoafn", m));
    assertEquals("khoẻ", typeWord("khoer", m));
    assertEquals("thuỷ", typeWord("thuyr", m));
    assertEquals("mái", typeWord("mais", m));
    assertEquals("mái", typeWord("masi", m));
  }

  @Test
  public void telexQuAndGiOnsets()
  {
    VietnameseInputEngine.Mode m = VietnameseInputEngine.Mode.TELEX;
    assertEquals("quá", typeWord("quas", m));
    assertEquals("quà", typeWord("quaf", m));
    assertEquals("quê", typeWord("quee", m));
    assertEquals("quý", typeWord("quys", m));
    assertEquals("quốc", typeWord("quoocs", m));
    assertEquals("quắt", typeWord("quawts", m));
    assertEquals("quơ", typeWord("quow", m));
    assertEquals("gì", typeWord("gif", m));
    assertEquals("già", typeWord("giaf", m));
    assertEquals("giờ", typeWord("giowf", m));
    assertEquals("giữ", typeWord("giuwx", m));
    assertEquals("giải", typeWord("giair", m));
    assertEquals("giường", typeWord("giuowngf", m));
  }

  @Test
  public void telexUndoAndStandaloneW()
  {
    VietnameseInputEngine.Mode m = VietnameseInputEngine.Mode.TELEX;
    assertEquals("as", typeWord("ass", m));
    assertEquals("af", typeWord("aff", m));
    assertEquals("aa", typeWord("aaa", m));
    assertEquals("ee", typeWord("eee", m));
    assertEquals("oo", typeWord("ooo", m));
    assertEquals("dd", typeWord("ddd", m));
    assertEquals("aw", typeWord("aww", m));
    assertEquals("ow", typeWord("oww", m));
    assertEquals("uw", typeWord("uww", m));
    assertEquals("w", typeWord("w", m));
    assertEquals("ww", typeWord("ww", m));
    assertEquals("tw", typeWord("tw", m));
    assertEquals("ư", typeWord("uw", m));
    assertEquals("uw", typeWord("uww", m));
    assertEquals("xoong", typeWord("xooong", m));
    assertEquals("a", typeWord("asz", m));
    assertEquals("az", typeWord("az", m));
  }

  @Test
  public void telexCaseAndEnglishSafe()
  {
    VietnameseInputEngine.Mode m = VietnameseInputEngine.Mode.TELEX;
    assertEquals("Đ", typeWord("Dd", m));
    assertEquals("Đà", typeWord("Ddaf", m));
    assertEquals("TOÁN", typeWord("TOANS", m));
    assertEquals("W", typeWord("W", m));
    assertEquals("WW", typeWord("WW", m));
    assertEquals("Ư", typeWord("UW", m));
    assertEquals("telex", typeWord("telex", m));
    assertEquals("android", typeWord("android", m));
    assertEquals("free", typeWord("free", m));
    assertEquals("street", typeWord("street", m));
    assertEquals("glass", typeWord("glass", m));
    assertEquals("just", typeWord("just", m));
    assertEquals("zoom", typeWord("zoom", m));
    assertEquals("kính", typeWord("kinhs", m));
    assertEquals("nghề", typeWord("ngheef", m));
    assertEquals("đc", typeWord("dcd", m));
  }

  @Test
  public void vniBasicAndUndo()
  {
    VietnameseInputEngine.Mode m = VietnameseInputEngine.Mode.VNI;
    assertEquals("tiếng", typeWord("tie6ng1", m));
    assertEquals("việt", typeWord("vie6t5", m));
    assertEquals("được", typeWord("d9u7o7c5", m));
    assertEquals("được", typeWord("duoc759", m));
    assertEquals("trường", typeWord("tru7o7ng2", m));
    assertEquals("trường", typeWord("truong72", m));
    assertEquals("ăn", typeWord("a8n", m));
    assertEquals("quắt", typeWord("qua8t1", m));
    assertEquals("giường", typeWord("giuong72", m));
    assertEquals("mưa", typeWord("mua7", m));
    assertEquals("a1", typeWord("a11", m));
    assertEquals("a6", typeWord("a66", m));
    assertEquals("o7", typeWord("o77", m));
    assertEquals("a8", typeWord("a88", m));
    assertEquals("d9", typeWord("d99", m));
    assertEquals("a", typeWord("a10", m));
    assertEquals("a0", typeWord("a0", m));
    assertEquals("123", typeWord("123", m));
  }

  @Test
  public void offMode()
  {
    assertEquals("tieengs", typeWord("tieengs", VietnameseInputEngine.Mode.OFF));
    assertEquals("a1", typeWord("a1", VietnameseInputEngine.Mode.OFF));
  }

  private String typeWordWithOptions(
      String keys, VietnameseInputEngine.Mode mode,
      boolean modernTone, boolean freeTone, boolean allowFjzw)
  {
    VietnameseInputEngine engine = new VietnameseInputEngine();
    StringBuilder buf = new StringBuilder();
    for (int i = 0; i < keys.length(); i++)
    {
      char c = keys.charAt(i);
      VietnameseInputEngine.ProcessResult res =
          engine.processChar(c, buf.toString(), mode, modernTone, freeTone, allowFjzw);
      if (res == null)
      {
        buf.append(c);
      }
      else
      {
        int start = Math.max(0, buf.length() - res.deleteBefore);
        buf.delete(start, buf.length());
        buf.append(res.commitText);
      }
    }
    return buf.toString();
  }

  @Test
  public void unikeyOptionsBehavior()
  {
    VietnameseInputEngine.Mode m = VietnameseInputEngine.Mode.TELEX;
    // Modern vs classic tone placement (oà, uý vs òa, úy)
    assertEquals("hoà", typeWordWithOptions("hoaf", m, true, true, false));
    assertEquals("hòa", typeWordWithOptions("hoaf", m, false, true, false));
    assertEquals("thuỷ", typeWordWithOptions("thuyr", m, true, true, false));
    assertEquals("thủy", typeWordWithOptions("thuyr", m, false, true, false));

    // Free tone placement on vs off (when off, tone must be typed before coda)
    assertEquals("toán", typeWordWithOptions("toans", m, true, true, false));
    assertEquals("toans", typeWordWithOptions("toans", m, true, false, false));
    assertEquals("toán", typeWordWithOptions("toasn", m, true, false, false));

    // Allow 'f j w z' as consonants
    assertEquals("fas", typeWordWithOptions("fas", m, true, true, false));
    assertEquals("fá", typeWordWithOptions("fas", m, true, true, true));
    assertEquals("zas", typeWordWithOptions("zas", m, true, true, false));
    assertEquals("zá", typeWordWithOptions("zas", m, true, true, true));
  }
}
