#!/usr/bin/env python

# Generate the settings activity and ConfigPrefs.java from a single definition.
#
# To update the generated files, run 'gradle test'.

import xml.etree.ElementTree as ET
from itertools import chain

def preferences():
  return [
    Screen("pref_screen_languages_title", [
      Category("pref_category_layout", [
        Custom("com.copecute.keyboard.prefs.LayoutsPreference"),
        Screen("pref_extra_keys_title", [
          Category("pref_extra_keys_custom", [
            Custom("com.copecute.keyboard.prefs.CustomExtraKeysPreference"),
          ]),
          Category("pref_extra_keys_internal", [
            Custom("com.copecute.keyboard.prefs.ExtraKeysPreference"),
          ]),
        ], key="screen_extra_keys", widget_layout="pref_screen_chevron"),
        Enum("number_row", [
          ("no_number_row", "pref_show_number_row_no_number_row"),
          ("no_symbols", "pref_show_number_row_no_symbols"),
          ("symbols", "pref_show_number_row_symbols"),
        ], title="pref_number_row_title"),
        Enum("show_numpad", [
          ("never", "pref_show_numpad_never"),
          ("landscape", "pref_show_numpad_landscape"),
          ("always", "pref_show_numpad_always"),
        ], default="landscape", title="pref_show_numpad_title"),
        Enum("numpad_layout", [
          ("high_first", "pref_numpad_layout_e_high_first"),
          ("low_first", "pref_numpad_layout_e_low_first"),
        ], title="pref_numpad_layout"),
        Enum("split_layout", [
          ("wide", "pref_split_layout_wide"),
          ("landscape", "pref_split_layout_landscape"),
          ("never", "pref_split_layout_never"),
        ], default="never", title="pref_split_layout"),
      ]),
    ], key="screen_languages",
       summary="@string/pref_screen_languages_summary",
       icon="ic_settings_languages",
       widget_layout="pref_screen_chevron"),

    Screen("pref_screen_vietnamese_title", [
      Category("pref_category_vietnamese", [
        Enum("vietnamese_typing_mode", [
          ("telex", "pref_vietnamese_typing_mode_telex"),
          ("vni", "pref_vietnamese_typing_mode_vni"),
          ("off", "pref_vietnamese_typing_mode_off"),
        ], default="telex", title="pref_vietnamese_typing_mode_title"),
        Bool("vietnamese_modern_tone", True,
             title="pref_vietnamese_modern_tone_title"),
        Bool("vietnamese_free_tone", True,
             title="pref_vietnamese_free_tone_title"),
        Bool("vietnamese_allow_fjzw", False,
             title="pref_vietnamese_allow_fjzw_title"),
      ]),
    ], key="screen_vietnamese",
       summary="@string/pref_screen_vietnamese_summary",
       icon="ic_settings_languages",
       widget_layout="pref_screen_chevron"),

    Screen("pref_screen_typing_title", [
      Category("pref_category_typing", [
        One_of("swipe_dist", [
          ("5", "pref_swipe_dist_e_very_short"),
          ("7.5", "pref_swipe_dist_e_short"),
          ("15", "pref_swipe_dist_e_default"),
          ("25", "pref_swipe_dist_e_far"),
          ("35", "pref_swipe_dist_e_very_far"),
        ], default="15", type_=TYPE.float_of_string,
           title="pref_swipe_dist_title",
           summary="@string/pref_swipe_dist_summary"),
        One_of("circle_sensitivity", [
          ("2", "pref_circle_sensitivity_e_high"),
          ("3", "pref_circle_sensitivity_e_medium"),
          ("4", "pref_circle_sensitivity_e_low"),
          ("12", "pref_circle_sensitivity_e_disabled"),
        ], type_=TYPE.int_of_string, title="pref_circle_sensitivity_title"),
        One_of("slider_sensitivity", [
          ("60", "pref_slider_sensitivity_slow"),
          ("30", "pref_slider_sensitivity_medium"),
          ("15", "pref_slider_sensitivity_fast"),
        ], default="30", type_=TYPE.float_of_string,
           title="pref_slider_sensitivity_title"),
        Int("longpress_timeout", 600, 50, 2000,
            title="pref_long_timeout_title", summary="%sms"),
        Bool("keyrepeat_enabled", True, title="pref_keyrepeat_enabled"),
        Int("longpress_interval", 65, 5, 100,
            title="pref_long_interval_title", summary="%sms",
            dependency="keyrepeat_enabled"),
        Bool("lock_double_tap", True, title="pref_lock_double_tap_title",
             summary="@string/pref_lock_double_tap_summary"),
        Enum("physical_keyboard_behavior", [
          ("hide", "pref_physical_keyboard_behavior_hide"),
          ("show", "pref_physical_keyboard_behavior_show"),
        ], title="pref_physical_keyboard_behavior"),
      ]),
    ], key="screen_typing",
       summary="@string/pref_screen_typing_summary",
       icon="ic_settings_typing",
       widget_layout="pref_screen_chevron"),

    Screen("pref_screen_theme_title", [
      Category("pref_category_style", [
        ActionPref("theme_pair",
                   title="pref_theme",
                   summary="@string/pref_theme_pair_summary",
                   widget_layout="pref_screen_chevron"),
        Screen("pref_keyboard_height_title", [
          Int("keyboard_height", 35, 10, 100,
              title="pref_portrait", summary="%s%%"),
          Int("keyboard_height_landscape", 50, 20, 65,
              title="pref_landscape", summary="%s%%"),
          Int("keyboard_height_unfolded", 35, 10, 50,
              title="pref_portrait_unfolded", summary="%s%%"),
          Int("keyboard_height_landscape_unfolded", 50, 20, 65,
              title="pref_landscape_unfolded", summary="%s%%"),
        ], key="screen_keyboard_height", widget_layout="pref_screen_chevron"),
        Screen("pref_margin_bottom_title", [
          Int("margin_bottom_portrait", 7, 0, 250,
              title="pref_portrait", summary="%sdp"),
          Int("margin_bottom_landscape", 3, 0, 120,
              title="pref_landscape", summary="%sdp"),
          Int("margin_bottom_portrait_unfolded", 7, 0, 250,
              title="pref_portrait_unfolded", summary="%sdp"),
          Int("margin_bottom_landscape_unfolded", 3, 0, 250,
              title="pref_landscape_unfolded", summary="%sdp"),
        ], key="screen_margin_bottom", widget_layout="pref_screen_chevron"),
        Screen("pref_horizontal_margin_title", [
          Int("horizontal_margin_portrait", 3, 0, 30,
              title="pref_portrait", summary="%sdp"),
          Int("horizontal_margin_landscape", 28, 0, 200,
              title="pref_landscape", summary="%sdp"),
          Int("horizontal_margin_portrait_unfolded", 3, 0, 30,
              title="pref_portrait_unfolded", summary="%sdp"),
          Int("horizontal_margin_landscape_unfolded", 28, 0, 200,
              title="pref_landscape_unfolded", summary="%sdp"),
        ], key="screen_horizontal_margin", widget_layout="pref_screen_chevron"),
        Float("character_size", 1.0, 0.75, 1.5,
              title="pref_character_size_title",
              summary="@string/pref_character_size_summary"),
        Float("key_vertical_margin", 1.5, 0, 5,
              title="pref_key_vertical_space", summary="%s%%"),
        Float("key_horizontal_margin", 2, 0, 5,
              title="pref_key_horizontal_space", summary="%s%%"),
        Int("label_brightness", 100, 50, 100,
            title="pref_label_brightness", summary="%s%%"),
        Int("keyboard_opacity", 100, 0, 100,
            title="pref_keyboard_opacity", summary="%s%%"),
        Int("key_opacity", 100, 0, 100,
            title="pref_key_opacity", summary="%s%%"),
        Int("key_activated_opacity", 100, 0, 100,
            title="pref_key_activated_opacity", summary="%s%%"),
        Bool("border_config", False, title="pref_border_config_title"),
        Int("custom_border_radius", 0, 0, 100,
            title="pref_corners_radius_title", summary="%s%%",
            dependency="border_config"),
        Float("custom_border_line_width", 0, 0, 5,
              title="pref_border_width_title", summary="%sdp",
              dependency="border_config"),
      ]),
    ], key="screen_theme",
       summary="@string/pref_screen_theme_summary",
       icon="ic_settings_theme",
       widget_layout="pref_screen_chevron"),

    Screen("pref_screen_correction_title", [
      Category("pref_category_suggestions", [
        Bool("autocapitalisation", False, title="pref_autocapitalisation_title",
             summary="@string/pref_autocapitalisation_summary"),
        Bool("suggestions", True, title="pref_suggestions_title",
             summary="@string/pref_suggestions_summary"),
        Float("suggestions_bar_height", 1.0, 0.6, 1.8,
              title="pref_suggestions_bar_height_title",
              summary="@string/pref_suggestions_size_summary",
              dependency="suggestions"),
        Float("suggestions_text_size", 1.0, 0.6, 1.8,
              title="pref_suggestions_text_size_title",
              summary="@string/pref_suggestions_size_summary",
              dependency="suggestions"),
        Bool("space_bar_auto_complete", False,
             title="pref_space_bar_auto_complete_title",
             summary="@string/pref_space_bar_auto_complete_summary"),
        Bool("suggestions_add_space", True,
             title="pref_suggestions_add_space_title",
             summary="@string/pref_suggestions_add_space_summary"),
      ]),
    ], key="screen_correction",
       summary="@string/pref_screen_correction_summary",
       icon="ic_settings_correction",
       widget_layout="pref_screen_chevron"),

    Screen("pref_screen_clipboard_title", [
      Category("pref_category_clipboard", [
        Bool("clipboard_history_enabled", True,
             title="pref_clipboard_history_enabled_title",
             summary="@string/pref_clipboard_history_enabled_summary"),
        One_of("clipboard_history_duration", [
          ("1", "pref_clipboard_history_duration_1"),
          ("5", "pref_clipboard_history_duration_5"),
          ("30", "pref_clipboard_history_duration_30"),
          ("-1", "pref_clipboard_history_duration_stop"),
        ], default="30", type_=TYPE.int_of_string,
           title="pref_clipboard_history_duration"),
      ]),
    ], key="screen_clipboard",
       summary="@string/pref_screen_clipboard_summary",
       icon="ic_settings_clipboard",
       widget_layout="pref_screen_chevron"),

    Screen("pref_screen_behavior_title", [
      Category("pref_category_behavior", [
        Enum("app_language", [
          ("system", "pref_app_language_system"),
          ("vi", "pref_app_language_vi"),
          ("en", "pref_app_language_en"),
          ("zh_CN", "pref_app_language_zh_cn"),
          ("zh_TW", "pref_app_language_zh_tw"),
          ("ja", "pref_app_language_ja"),
          ("ko", "pref_app_language_ko"),
          ("fr", "pref_app_language_fr"),
          ("de", "pref_app_language_de"),
          ("es", "pref_app_language_es"),
          ("ru", "pref_app_language_ru"),
        ], default="system", title="pref_app_language_title"),
        Bool("vibrate_custom", True, title="pref_vibrate_custom"),
        Int("vibrate_duration", 5, 0, 100,
            title="pref_vibrate_duration_title", summary="%sms",
            dependency="vibrate_custom"),
        Enum("change_method_key_replacement", [
          ("picker", "pref_change_method_key_replacement_e_picker"),
          ("prev", "pref_change_method_key_replacement_e_prev"),
          ("next", "pref_change_method_key_replacement_e_next"),
        ], default="picker", title="pref_change_method_key_replacement_title"),
        Enum("number_entry_layout", [
          ("pin", "pref_number_entry_layout_pin"),
          ("number", "pref_number_entry_layout_number"),
          ("normal", "pref_number_entry_layout_normal"),
        ], title="pref_number_entry_title"),
      ]),
    ], key="screen_behavior",
       summary="@string/pref_screen_behavior_summary",
       icon="ic_settings_preferences",
       widget_layout="pref_screen_chevron"),

    Screen("pref_screen_web_search_title", [
      Category("pref_category_web_search", [
        ActionPref("web_search_url",
                   title="pref_web_search_url_title",
                   summary="@string/pref_web_search_url_summary"),
        Int("web_search_height", 90, 50, 100,
            title="pref_web_search_height_title",
            summary="%s%%"),
        ActionPref("web_search_browser",
                   title="pref_web_search_browser_title",
                   summary="@string/pref_web_search_browser_summary"),
        ActionPref("web_search_test",
                   title="pref_web_search_test_title",
                   summary="@string/pref_web_search_test_summary"),
      ]),
    ], key="screen_web_search",
       summary="@string/pref_screen_web_search_summary",
       icon="ic_toolbar_search",
       widget_layout="pref_screen_chevron"),

    Screen("pref_screen_voice_title", [
      Category("pref_category_voice", [
        Bool("voice_bluetooth_mic", False,
             title="pref_voice_bluetooth_mic_title",
             summary="@string/pref_voice_bluetooth_mic_summary"),
        One_of("voice_auto_stop_seconds", [
          ("0", "pref_voice_auto_stop_off"),
          ("3", "pref_voice_auto_stop_3"),
          ("5", "pref_voice_auto_stop_5"),
          ("10", "pref_voice_auto_stop_10"),
        ], default="5", type_=TYPE.int_of_string,
           title="pref_voice_auto_stop_title"),
        Enum("voice_language", [
          ("auto", "pref_voice_lang_auto"),
          ("vi_VN", "pref_voice_lang_vi"),
          ("en_US", "pref_voice_lang_en_us"),
          ("en_GB", "pref_voice_lang_en_gb"),
          ("ja_JP", "pref_voice_lang_ja"),
          ("ko_KR", "pref_voice_lang_ko"),
          ("zh_CN", "pref_voice_lang_zh"),
        ], default="auto", title="pref_voice_language_title"),
        Bool("voice_partial_results", True,
             title="pref_voice_partial_results_title",
             summary="@string/pref_voice_partial_results_summary"),
      ]),
    ], key="screen_voice_typing",
       summary="@string/pref_screen_voice_summary",
       icon="ic_toolbar_mic",
       widget_layout="pref_screen_chevron"),

    ActionPref("open_dictionaries",
               title="pref_screen_dictionaries_title",
               summary="@string/pref_screen_dictionaries_summary",
               icon="ic_settings_dict",
               widget_layout="pref_screen_chevron"),

    Screen("pref_screen_about_title", [
      Category("pref_category_about_legal", [
        ActionPref("about_tos",
                   title="pref_about_tos_title",
                   summary="@string/pref_about_tos_summary",
                   widget_layout="pref_screen_chevron"),
        ActionPref("about_privacy",
                   title="pref_about_privacy_title",
                   summary="@string/pref_about_privacy_summary",
                   widget_layout="pref_screen_chevron"),
        ActionPref("about_license",
                   title="pref_about_license_title",
                   summary="@string/pref_about_license_summary",
                   widget_layout="pref_screen_chevron"),
      ]),
      Category("pref_category_about_info", [
        ActionPref("about_version",
                   title="pref_about_version_title",
                   summary="@string/pref_about_version_summary"),
        ActionPref("about_author",
                   title="pref_about_author_title",
                   summary="@string/pref_about_author_summary",
                   widget_layout="pref_screen_chevron"),
      ]),
    ], key="screen_about",
       summary="@string/pref_screen_about_summary",
       icon="ic_settings_about",
       widget_layout="pref_screen_chevron"),
  ]

def bool_value(v): return "true" if v else "false"
def int_value(v): return str(int(v))
def float_value(v): return "%rf" % float(v)
def string_value(v): return '"%s"' % v

class Type:
    def __init__(self, typ, getter, java_value, xml_value, conv_code=None):
        self.typ = typ
        self.getter = getter
        self.java_value = java_value
        self.xml_value = xml_value
        self.conv_code = conv_code

    def java_load(self, key, default):
        return 'prefs.%s("%s", %s)' % (
                self.getter, key, self.java_value(default))

class ConvType(Type):
    def __init__(self, type_, stored, conv, conv_code):
        super().__init__(
                type_.typ, stored.getter, type_.java_value, stored.xml_value,
                conv_code=conv_code)
        self.stored = stored
        self.conv = conv

    def java_load(self, key, default):
        return "%s(%s, %s)" % (
                self.conv, self.stored.java_load(key, default),
                self.java_value(default))

def enum_type(name, values):
    name = name.capitalize()
    def value(c): return "%s.%s" % (name, c.capitalize())
    type_ = Type(name, "", value, str)
    constrs = [ ( k, k.capitalize() ) for k, _ in values ]
    return ConvType(type_, TYPE.string, "%s.of_string" % name, """
  static enum %(name)s
  {
    %(constrs)s;

    static %(name)s of_string(String s, %(name)s def)
    {
      switch (s)
      {
        %(cases)s
        default: return def;
      }
    }
  }""" % {
      "name": name,
      "constrs": ",\n    ".join(( c for _, c in constrs )),
      "cases": "\n        ".join((
          "case \"%s\": return %s;" % (s, c) for s, c in constrs
          ))
      })

class TYPE:
    boolean = Type("boolean", "getBoolean", bool_value, bool_value)
    int = Type("int", "getInt", int_value, str)
    float = Type("float", "getFloat", float_value, str)
    string = Type("String", "getString", string_value, str)

    int_of_string = ConvType(int, string, "int_of_string", """
  static int int_of_string(String s, int def)
  {
    try { return Integer.parseInt(s); }
    catch (Exception _e) { return def; }
  }""")

    float_of_string = ConvType(float, string, "float_of_string", """
  static float float_of_string(String s, float def)
  {
    try { return Float.parseFloat(s); }
    catch (Exception _e) { return def; }
  }""")

class BasePref:
    def __init__(self, pref_class, attrs={}, title=None, summary=None,
                 dependency=None, icon=None, widget_layout=None, key=None):
        attrs = dict(attrs)
        if key is not None:
            attrs["android:key"] = key
        if title is not None:
            attrs["android:title"] = "@string/" + title
        if summary is not None:
            attrs["android:summary"] = summary
        if dependency is not None:
            attrs["android:dependency"] = dependency
        if icon is not None:
            attrs["android:icon"] = "@drawable/" + icon
        if widget_layout is not None:
            attrs["android:widgetLayout"] = "@layout/" + widget_layout
        self.pref_class = pref_class
        self.attrs = attrs

    def settings_element(self, parent):
        return ET.SubElement(parent, self.pref_class, attrib=self.attrs)

    def flat_element(self, parent):
        return self.settings_element(parent)

    def arrays_elements(self, parent): pass

    def java_bindings(self): return []

class ValuePref(BasePref):
    """Preference that has a value in ConfigPrefs.java."""

    def __init__(self, pref_class, key, default, type_, attrs={}, **kw):
        attrs = {
                "android:key": key,
                "android:defaultValue": type_.xml_value(default),
                **attrs
                }
        super().__init__(pref_class, attrs=attrs, **kw)
        self.java_binding = { "key": key, "type": type_, "default": default }

    def java_bindings(self):
        yield self.java_binding

class Bool(ValuePref):
    def __init__(self, key, default, **kw):
        super().__init__("SwitchPreference", key, default, TYPE.boolean,
                         **kw)

class Int(ValuePref):
    def __init__(self, key, default, min, max, **kw):
        attrs = { "min": str(min), "max": str(max) }
        super().__init__(
                "com.copecute.keyboard.prefs.IntSlideBarPreference", key, default,
                TYPE.int, attrs=attrs, **kw)

class Float(ValuePref):
    def __init__(self, key, default, min, max, **kw):
        attrs = { "min": str(min), "max": str(max) }
        super().__init__(
                "com.copecute.keyboard.prefs.SlideBarPreference", key, default,
                TYPE.float, attrs=attrs, **kw)

class One_of(ValuePref):
    """Generate a value in ConfigPrefs.java and arrays in prefs_values.xml."""

    def __init__(self, key, values, default=None, type_=TYPE.string,
                 summary="%s", **kw):
        if default is None:
            default = values[0][0]
        arr_entries = "pref_%s_entries" % key
        arr_values = "pref_%s_values" % key
        self.arrays = [
                ( arr_entries, [ "@string/" + s for _, s in values ] ),
                ( arr_values, [ v for v, _ in values ] )
                ]
        attrs = {
                "android:entries": "@array/" + arr_entries,
                "android:entryValues": "@array/" + arr_values
                }
        super().__init__(
                "ListPreference", key, default, type_, summary=summary,
                attrs=attrs, **kw)

    def arrays_elements(self, parent):
        for name, items in self.arrays:
            arr = ET.SubElement(parent, "string-array", attrib={ "name": name })
            for it in items:
                ET.SubElement(arr, "item").text = it

class Enum(One_of):
    """Like One_of but also generate a Java enum."""

    def __init__(self, key, values, **kw):
        super().__init__(key, values, type_=enum_type(key, values), **kw)

class Custom(BasePref): pass

class ActionPref(BasePref):
    def __init__(self, key, **kw):
        super().__init__("Preference", attrs={ "android:key": key }, **kw)

class Group(BasePref):
    def __init__(self, pref_class, title, children, **kw):
        super().__init__(pref_class, title=title, **kw)
        self.children = children

    def settings_element(self, parent):
        elt = super().settings_element(parent)
        for c in self.children:
            c.settings_element(elt)
        return elt

    def flat_element(self, parent):
        elt = super().settings_element(parent)
        for c in self.children:
            c.flat_element(elt)
        return elt

    def arrays_elements(self, parent):
        for c in self.children:
            c.arrays_elements(parent)

    def java_bindings(self):
        for c in self.children:
            yield from c.java_bindings()

    def collect_screens(self, dst):
        for c in self.children:
            if isinstance(c, Group):
                c.collect_screens(dst)

class Category(Group):
    def __init__(self, title, children, **kw):
        super().__init__("PreferenceCategory", title, children, **kw)

class Screen(Group):
    def __init__(self, title, children, key=None, **kw):
        super().__init__("PreferenceScreen", title, children, key=key, **kw)
        self.screen_key = key

    def flat_element(self, parent):
        # Emit a plain <Preference> shortcut instead of <PreferenceScreen> so
        # PreferenceFragment never opens a rogue default dialog.
        return ET.SubElement(parent, "Preference", attrib=self.attrs)

    def collect_screens(self, dst):
        if self.screen_key is not None:
            dst.append(self)
        super().collect_screens(dst)

def collect_all_screens(prefs):
    screens = []
    for p in prefs:
        if isinstance(p, Screen):
            p.collect_screens(screens)
        elif isinstance(p, Group):
            for c in p.children:
                if isinstance(c, Screen):
                    c.collect_screens(screens)
    return screens

GENERATED_WARNING = "Generated by scripts/gen_prefs.py, do not edit. Run 'gradle test' to update."

def java_bindings():
    return list(chain.from_iterable( p.java_bindings() for p in preferences() ))

# res/xml/settings.xml
def gen_settings_xml():
    root = ET.Element("PreferenceScreen", attrib={
            "xmlns:android": "http://schemas.android.com/apk/res/android" })
    root.append(ET.Comment(text=" %s " % GENERATED_WARNING))
    for p in preferences():
        p.settings_element(root)
    return root

# res/values/prefs_values.xml
def gen_arrays_xml():
    root = ET.Element("resources")
    root.append(ET.Comment(text=" %s " % GENERATED_WARNING))
    for p in preferences():
        p.arrays_elements(root)
    return root

# srcs/com.copecute.keyboard/ConfigPrefs.java
def gen_config_prefs_java():
    fields = []
    loads = []
    types = set()
    for o in java_bindings():
        type_ = o["type"]
        fields.append("public %s %s;" % (type_.typ, o["key"]))
        loads.append("%s = %s;" % (
                o["key"], type_.java_load(o["key"], o["default"])))
        types.add(type_)
    convs = [ t.conv_code for t in sorted(types, key=lambda t: t.typ) if t.conv_code is not None ]
    return """package com.copecute.keyboard;

import android.content.SharedPreferences;

/** %(warning)s */
public class ConfigPrefs
{
  %(fields)s

  protected void load(SharedPreferences prefs)
  {
    %(loads)s
  }
%(convs)s
}
""" % {
        "warning": GENERATED_WARNING,
        "fields": "\n  ".join(fields),
        "loads": "\n    ".join(loads),
        "convs": "\n".join(convs)
        }

def write_text(path, contents):
    with open(path, "w") as out:
        out.write(contents)
    print("Generated %s" % path)

def write_xml(path, root):
    ET.indent(root)
    text = ET.tostring(root, encoding="unicode", xml_declaration=True)
    write_text(path, text + "\n")

def gen_flat_screen_xml(children):
    root = ET.Element("PreferenceScreen", attrib={
            "xmlns:android": "http://schemas.android.com/apk/res/android" })
    root.append(ET.Comment(text=" %s " % GENERATED_WARNING))
    for p in children:
        p.flat_element(root)
    return root

write_xml("res/xml/settings.xml", gen_settings_xml())
write_xml("res/xml/settings_root.xml", gen_flat_screen_xml(preferences()))
for scr in collect_all_screens(preferences()):
    fname = "res/xml/settings_%s.xml" % scr.screen_key.removeprefix("screen_")
    write_xml(fname, gen_flat_screen_xml(scr.children))
write_xml("res/values/prefs_values.xml", gen_arrays_xml())
write_text("srcs/com.copecute.keyboard/ConfigPrefs.java", gen_config_prefs_java())
