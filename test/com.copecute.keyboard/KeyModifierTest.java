package com.copecute.keyboard;

import com.copecute.keyboard.KeyModifier;
import com.copecute.keyboard.KeyValue;
import org.junit.Test;
import static com.copecute.keyboard.TestUtils.*;
import static org.junit.Assert.*;

public class KeyModifierTest
{
  public KeyModifierTest() {}

  @Test
  public void compose() throws Exception
  {
    assertEquals(eval("compose", "space", "space"), key("nbsp"));
    assertEquals(eval("compose", "-", "space"), str("~"));
    assertEquals(eval("compose", "space", "-"), str("~"));
  }
}
