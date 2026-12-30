package com.copecute.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.inputmethodservice.InputMethodService;
import android.os.Build.VERSION;
import android.os.IBinder;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import androidx.core.graphics.Insets;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

public final class Utils
{
  /** Turn the first letter of a string uppercase. */
  public static String capitalize_string(String s)
  {
    if (s.length() < 1)
      return s;
    // Make sure not to cut a code point in half
    int i = s.offsetByCodePoints(0, 1);
    return s.substring(0, i).toUpperCase(Locale.getDefault()) + s.substring(i);
  }

  /** Like [dialog.show()] but properly configure layout params when called
      from an IME. [token] is the input view's [getWindowToken()]. */
  public static void show_dialog_on_ime(AlertDialog dialog,
      InputMethodService ims)
  {
    show_dialog_on_ime(dialog,
        ims.getWindow().getWindow().getDecorView().getWindowToken());
  }

  public static void show_dialog_on_ime(AlertDialog dialog, IBinder token)
  {
    Window win = dialog.getWindow();
    WindowManager.LayoutParams lp = win.getAttributes();
    lp.token = token;
    lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
    win.setAttributes(lp);
    win.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
    dialog.show();
  }

  public static String read_all_utf8(InputStream inp) throws Exception
  {
    return new String(read_all_bytes(inp), "UTF-8");
  }

  /** Read all bytes of [inp] then close it. */
  public static byte[] read_all_bytes(InputStream inp) throws IOException
  {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try
    {
      byte[] buff = new byte[128000];
      int l;
      while ((l = inp.read(buff)) != -1)
        out.write(buff, 0, l);
    }
    finally { inp.close(); }
    return out.toByteArray();
  }

  /** Apply system bar & display cutout insets as padding while preserving
      existing padding and leaving insets unconsumed for sibling overlays. */
  public static void applySystemBarInsetsPadding(
      final View view, final boolean applyTop, final boolean applyBottom)
  {
    final int baseLeft = view.getPaddingLeft();
    final int baseTop = view.getPaddingTop();
    final int baseRight = view.getPaddingRight();
    final int baseBottom = view.getPaddingBottom();
    ViewCompat.setOnApplyWindowInsetsListener(view, new OnApplyWindowInsetsListener() {
      @Override
      public WindowInsetsCompat onApplyWindowInsets(View v, WindowInsetsCompat windowInsets)
      {
        Insets bars = windowInsets.getInsets(
            WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
        v.setPadding(
            baseLeft + bars.left,
            baseTop + (applyTop ? bars.top : 0),
            baseRight + bars.right,
            baseBottom + (applyBottom ? bars.bottom : 0));
        return windowInsets;
      }
    });
    ViewCompat.requestApplyInsets(view);
  }

  public static boolean isKeyboardEnabled(Context ctx)
  {
    InputMethodManager imm =
      (InputMethodManager)ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
    if (imm == null)
      return false;
    String pkg = ctx.getPackageName();
    for (InputMethodInfo info : imm.getEnabledInputMethodList())
    {
      if (pkg.equals(info.getPackageName()))
        return true;
    }
    return false;
  }

  public static boolean isKeyboardSelected(Context ctx)
  {
    String defaultIme = Settings.Secure.getString(
        ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
    return defaultIme != null && defaultIme.startsWith(ctx.getPackageName() + "/");
  }

  public static boolean isImeReady(Context ctx)
  {
    return isKeyboardEnabled(ctx) && isKeyboardSelected(ctx);
  }

  /** Redirects to [LauncherActivity] and finishes [activity] if the IME is not
      both enabled and selected. Returns true if redirected. */
  public static boolean redirectToWelcomeIfNotReady(Activity activity)
  {
    if (isImeReady(activity))
      return false;
    Intent i = new Intent(activity, LauncherActivity.class);
    i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    activity.startActivity(i);
    activity.finish();
    return true;
  }

  public static String getAppLanguage(Context ctx)
  {
    try
    {
      SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
      return prefs.getString("app_language", "system");
    }
    catch (Exception _e)
    {
      return "system";
    }
  }

  public static void setAppLanguage(Context ctx, String lang)
  {
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
    prefs.edit().putString("app_language", lang).apply();
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(ctx, prefs);
  }

  public static Context wrapAppLocale(Context base)
  {
    String lang = getAppLanguage(base);
    if (lang == null || lang.isEmpty() || "system".equals(lang))
      return base;
    Locale locale = Locale.forLanguageTag(lang.replace('_', '-'));
    Configuration conf = new Configuration(base.getResources().getConfiguration());
    conf.setLocale(locale);
    return base.createConfigurationContext(conf);
  }

  /** Resolve the [Locale] corresponding to a keyboard layout for localized
      action labels and spacebar language display across all languages. */
  public static Locale resolveLayoutLocale(KeyboardData layout, Config cfg)
  {
    if (layout != null)
    {
      if (layout.vietnamese)
        return new Locale("vi");
      String n = (layout.name != null) ? layout.name : "";
      String nl = n.toLowerCase(Locale.ROOT);
      String sc = (layout.script != null) ? layout.script.toLowerCase(Locale.ROOT) : "";

      if (nl.contains("(us)") || nl.contains("(uk)") || nl.contains("(gb)")
          || nl.contains("(ca)") || nl.contains("(au)") || nl.contains("(ie)")
          || nl.equals("qwerty") || nl.equals("dvorak") || nl.equals("colemak"))
        return Locale.ENGLISH;
      if (nl.contains("(fr)") || nl.contains("bépo") || nl.contains("bepo"))
        return Locale.FRENCH;
      if (nl.contains("(de)") || nl.equals("bone") || nl.equals("neo 2"))
        return Locale.GERMAN;
      if (nl.contains("(es)")) return new Locale("es");
      if (nl.contains("(it)")) return Locale.ITALIAN;
      if (nl.contains("(pt)") || nl.contains("(br)")) return new Locale("pt");
      if (nl.contains("(ru)") || (sc.equals("cyrillic") && nl.contains("jcuken")))
        return new Locale("ru");
      if (nl.contains("(ukrainian)") || nl.contains("(ua)")) return new Locale("uk");
      if (nl.contains("(pl)")) return new Locale("pl");
      if (nl.contains("(nl)") || nl.contains("(be)")) return new Locale("nl");
      if (nl.contains("(tr)")) return new Locale("tr");
      if (nl.contains("(cz)") || nl.contains("(cs)")) return new Locale("cs");
      if (nl.contains("(da)") || nl.contains("(dk)")) return new Locale("da");
      if (nl.contains("(fi)")) return new Locale("fi");
      if (nl.contains("(hu)")) return new Locale("hu");
      if (nl.contains("(ro)")) return new Locale("ro");
      if (nl.contains("(et)") || nl.contains("(ee)")) return new Locale("et");
      if (nl.contains("(lv)")) return new Locale("lv");
      if (nl.contains("(sl)") || nl.contains("(si)")) return new Locale("sl");
      if (nl.contains("(jp)") || sc.equals("hiragana") || sc.equals("katakana"))
        return Locale.JAPANESE;
      if (nl.contains("(kr)") || sc.equals("hangul")) return Locale.KOREAN;
      if (nl.contains("(cn)") || nl.contains("pinyin")) return Locale.SIMPLIFIED_CHINESE;
      if (nl.contains("(tw)") || nl.contains("zhuyin")) return Locale.TRADITIONAL_CHINESE;
      if (nl.contains("(ir)") || nl.contains("persian")) return new Locale("fa");
      if (sc.equals("arabic")) return new Locale("ar");
      if (sc.equals("devanagari") || nl.contains("(in)")) return new Locale("hi");
      if (sc.equals("thai") || nl.contains("(th)")) return new Locale("th");
      if (sc.equals("tamil") || nl.contains("(ta)")) return new Locale("ta");
      if (sc.equals("malayalam")) return new Locale("ml");
      if (sc.equals("bengali") || nl.contains("(bd)")) return new Locale("bn", "BD");
      if (sc.equals("myanmar")) return new Locale("my");
      if (sc.equals("sinhala")) return new Locale("si");
      if (sc.equals("hebrew") || nl.contains("(il)")) return new Locale("iw");
      if (sc.equals("greek")) return new Locale("el");
      if (sc.equals("latin")) return Locale.ENGLISH;
    }
    if (cfg != null && cfg.device_locales != null && cfg.device_locales.default_ != null)
    {
      String tag = cfg.device_locales.default_.lang_tag;
      if (tag != null && !tag.isEmpty())
        return Locale.forLanguageTag(tag);
    }
    return Locale.getDefault();
  }
}
