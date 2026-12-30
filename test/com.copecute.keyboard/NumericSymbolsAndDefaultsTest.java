package com.copecute.keyboard;

import com.copecute.keyboard.prefs.ExtraKeysPreference;
import java.io.File;
import java.util.HashSet;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import static org.junit.Assert.*;

public class NumericSymbolsAndDefaultsTest
{
  private static final String REQUIRED_SYMBOLS =
      "@#₫_&-+()/*\"':;!?~`|•√π÷×§∆£€$¢^°={}\\%©®™✓[]<>,.";

  private void collectKeyStrings(File xmlFile, Set<String> outStrings, Set<Integer> outKeyEvents)
      throws Exception
  {
    Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile);
    NodeList keys = doc.getElementsByTagName("key");
    for (int i = 0; i < keys.getLength(); i++)
    {
      NamedNodeMap attrs = keys.item(i).getAttributes();
      for (int a = 0; a < attrs.getLength(); a++)
      {
        Node attr = attrs.item(a);
        String attrName = attr.getNodeName();
        if (!attrName.startsWith("key") && !"c".equals(attrName)
            && !"nw".equals(attrName) && !"ne".equals(attrName)
            && !"sw".equals(attrName) && !"se".equals(attrName)
            && !"w".equals(attrName) && !"e".equals(attrName)
            && !"n".equals(attrName) && !"s".equals(attrName))
          continue;
        String val = attr.getNodeValue();
        if (val.startsWith("loc "))
          val = val.substring(4);
        KeyValue kv = KeyValue.getKeyByName(val);
        assertNotNull("Failed to parse key value: " + val, kv);
        if (kv.getKind() == KeyValue.Kind.Char)
          outStrings.add(String.valueOf(kv.getChar()));
        else if (kv.getKind() == KeyValue.Kind.String)
          outStrings.add(kv.getString());
        else if (kv.getKind() == KeyValue.Kind.Keyevent)
          outKeyEvents.add(kv.getKeyevent());
      }
    }
  }

  private File resolveResXml(String name)
  {
    File f = new File("res/xml/" + name);
    if (!f.exists())
      f = new File("Cope-Keyboard/res/xml/" + name);
    assertTrue("Missing " + f.getPath(), f.exists());
    return f;
  }

  @Test
  public void numericLayoutsContainAllRequiredSymbolsAndFKeys() throws Exception
  {
    Set<String> symbols = new HashSet<String>();
    Set<Integer> keyEvents = new HashSet<Integer>();

    collectKeyStrings(resolveResXml("numeric.xml"), symbols, keyEvents);
    collectKeyStrings(resolveResXml("numeric_symbols.xml"), symbols, keyEvents);

    for (int i = 0; i < REQUIRED_SYMBOLS.length(); i++)
    {
      String ch = String.valueOf(REQUIRED_SYMBOLS.charAt(i));
      assertTrue("Missing symbol in 123+ layouts: " + ch, symbols.contains(ch));
    }

    for (int f = android.view.KeyEvent.KEYCODE_F1; f <= android.view.KeyEvent.KEYCODE_F12; f++)
    {
      assertTrue("Missing F-key code " + f + " in 123+ layouts", keyEvents.contains(f));
    }
  }

  @Test
  public void extraKeysDefaultIncludesAltUndoAndRedo()
  {
    assertTrue(ExtraKeysPreference.default_checked("alt"));
    assertTrue(ExtraKeysPreference.default_checked("undo"));
    assertTrue(ExtraKeysPreference.default_checked("redo"));
  }

  @Test
  public void functionKeysUseConsistentSmallerFont()
  {
    for (int i = 1; i <= 12; i++)
    {
      KeyValue kv = KeyValue.getSpecialKeyByName("f" + i);
      assertNotNull(kv);
      assertTrue("f" + i + " should have FLAG_SMALLER_FONT",
          kv.hasFlagsAny(KeyValue.FLAG_SMALLER_FONT));
    }
  }

  @Test
  public void stickyModifiersHaveDoubleTapLockFlag()
  {
    String[] mods = {"shift", "ctrl", "alt", "fn", "meta"};
    for (String m : mods)
    {
      KeyValue kv = KeyValue.getSpecialKeyByName(m);
      assertNotNull(kv);
      assertTrue(m + " should have FLAG_DOUBLE_TAP_LOCK",
          kv.hasFlagsAny(KeyValue.FLAG_DOUBLE_TAP_LOCK));
    }
  }
}
