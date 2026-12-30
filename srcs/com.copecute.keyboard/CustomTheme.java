package com.copecute.keyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.Base64;
import android.view.ContextThemeWrapper;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Serializable custom keyboard theme supporting colors, borders, spacing,
 * label size, and opacity overrides via JSON import/export/editing.
 */
public final class CustomTheme {
  public static final String PREF_KEY = "custom_themes_json";
  public static final String THEME_PREFIX = "custom:";

  public String id;
  public String name;
  public boolean isLightTheme;

  public int colorKeyboard;
  public boolean hasKeyboardGradient;
  public int keyboardGradientStart;
  public int keyboardGradientEnd;

  public int colorKey;
  public int colorKeyActivated;
  public int colorKeyAction;
  public int colorKeySpaceBar;

  public int colorLabel;
  public int colorLabelPressed;
  public int colorLabelActivated;
  public int colorLabelLocked;
  public int colorSubLabel;

  public int keyBorderColorLeft;
  public int keyBorderColorTop;
  public int keyBorderColorRight;
  public int keyBorderColorBottom;

  public float keyBorderRadiusDp;
  public float keyBorderWidthDp;
  public float keyBorderWidthActivatedDp;

  // Optional overrides (-1 means inherit from user settings)
  public float characterSize = -1f;
  public float keyVerticalMargin = -1f;
  public float keyHorizontalMargin = -1f;
  public int labelBrightness = -1;
  public int keyboardOpacity = -1;
  public int keyOpacity = -1;
  public int keyActivatedOpacity = -1;

  public String backgroundImageBase64 = null;
  public int backgroundDim = 25; // 0..100 toward white (light) or black (dark)

  public static String toHexColor(int color) {
    return String.format("#%08X", color);
  }

  public static int parseColor(String s) {
    return Color.parseColor(s.trim());
  }

  public JSONObject toJson() throws JSONException {
    JSONObject o = new JSONObject();
    o.put("id", id);
    o.put("name", name);
    o.put("isLightTheme", isLightTheme);
    o.put("colorKeyboard", toHexColor(colorKeyboard));
    o.put("hasKeyboardGradient", hasKeyboardGradient);
    if (hasKeyboardGradient) {
      o.put("keyboardGradientStart", toHexColor(keyboardGradientStart));
      o.put("keyboardGradientEnd", toHexColor(keyboardGradientEnd));
    }
    o.put("colorKey", toHexColor(colorKey));
    o.put("colorKeyActivated", toHexColor(colorKeyActivated));
    o.put("colorKeyAction", toHexColor(colorKeyAction));
    o.put("colorKeySpaceBar", toHexColor(colorKeySpaceBar));
    o.put("colorLabel", toHexColor(colorLabel));
    o.put("colorLabelPressed", toHexColor(colorLabelPressed));
    o.put("colorLabelActivated", toHexColor(colorLabelActivated));
    o.put("colorLabelLocked", toHexColor(colorLabelLocked));
    o.put("colorSubLabel", toHexColor(colorSubLabel));
    o.put("keyBorderColorLeft", toHexColor(keyBorderColorLeft));
    o.put("keyBorderColorTop", toHexColor(keyBorderColorTop));
    o.put("keyBorderColorRight", toHexColor(keyBorderColorRight));
    o.put("keyBorderColorBottom", toHexColor(keyBorderColorBottom));
    o.put("keyBorderRadiusDp", (double) keyBorderRadiusDp);
    o.put("keyBorderWidthDp", (double) keyBorderWidthDp);
    o.put("keyBorderWidthActivatedDp", (double) keyBorderWidthActivatedDp);
    if (characterSize > 0f)
      o.put("characterSize", (double) characterSize);
    if (keyVerticalMargin >= 0f)
      o.put("keyVerticalMargin", (double) keyVerticalMargin);
    if (keyHorizontalMargin >= 0f)
      o.put("keyHorizontalMargin", (double) keyHorizontalMargin);
    if (labelBrightness >= 0)
      o.put("labelBrightness", labelBrightness);
    if (keyboardOpacity >= 0)
      o.put("keyboardOpacity", keyboardOpacity);
    if (keyOpacity >= 0)
      o.put("keyOpacity", keyOpacity);
    if (keyActivatedOpacity >= 0)
      o.put("keyActivatedOpacity", keyActivatedOpacity);
    if (backgroundImageBase64 != null && !backgroundImageBase64.isEmpty())
    {
      o.put("backgroundImageBase64", backgroundImageBase64);
      o.put("backgroundDim", backgroundDim);
    }
    else if (backgroundDim != 25)
    {
      o.put("backgroundDim", backgroundDim);
    }
    return o;
  }

  public String toPrettyJson() throws JSONException {
    return toJson().toString(2);
  }

  public static CustomTheme fromJson(String jsonStr, String forcedId) throws Exception {
    JSONObject o = new JSONObject(jsonStr);
    CustomTheme t = new CustomTheme();
    t.id = (forcedId != null && !forcedId.isEmpty())
        ? forcedId
        : o.optString("id", "custom_" + UUID.randomUUID().toString().substring(0, 8));
    if (t.id.isEmpty())
      t.id = "custom_" + UUID.randomUUID().toString().substring(0, 8);
    t.name = o.optString("name", "Custom Theme").trim();
    if (t.name.isEmpty())
      t.name = "Custom Theme";
    t.isLightTheme = o.optBoolean("isLightTheme", false);
    t.colorKeyboard = parseColor(o.getString("colorKeyboard"));
    t.hasKeyboardGradient = o.optBoolean("hasKeyboardGradient", false);
    if (t.hasKeyboardGradient) {
      t.keyboardGradientStart = parseColor(o.getString("keyboardGradientStart"));
      t.keyboardGradientEnd = parseColor(o.getString("keyboardGradientEnd"));
    }
    t.colorKey = parseColor(o.getString("colorKey"));
    t.colorKeyActivated = parseColor(o.optString("colorKeyActivated", toHexColor(t.colorKey)));
    t.colorKeyAction = parseColor(o.optString("colorKeyAction", toHexColor(t.colorKey)));
    t.colorKeySpaceBar = parseColor(o.optString("colorKeySpaceBar", toHexColor(t.colorKey)));
    t.colorLabel = parseColor(o.getString("colorLabel"));
    t.colorLabelPressed = parseColor(o.optString("colorLabelPressed", toHexColor(t.colorLabel)));
    t.colorLabelActivated = parseColor(o.optString("colorLabelActivated", toHexColor(t.colorLabel)));
    t.colorLabelLocked = parseColor(o.optString("colorLabelLocked", "#33CC33"));
    t.colorSubLabel = parseColor(o.optString("colorSubLabel", toHexColor(t.colorLabel)));
    String defBorder = toHexColor(t.colorKey);
    t.keyBorderColorLeft = parseColor(o.optString("keyBorderColorLeft", defBorder));
    t.keyBorderColorTop = parseColor(o.optString("keyBorderColorTop", defBorder));
    t.keyBorderColorRight = parseColor(o.optString("keyBorderColorRight", defBorder));
    t.keyBorderColorBottom = parseColor(o.optString("keyBorderColorBottom", defBorder));
    t.keyBorderRadiusDp = (float) o.optDouble("keyBorderRadiusDp", 5.0);
    t.keyBorderWidthDp = (float) o.optDouble("keyBorderWidthDp", 0.0);
    t.keyBorderWidthActivatedDp = (float) o.optDouble("keyBorderWidthActivatedDp", 0.0);
    t.characterSize = o.has("characterSize") ? (float) o.getDouble("characterSize") : -1f;
    t.keyVerticalMargin = o.has("keyVerticalMargin") ? (float) o.getDouble("keyVerticalMargin") : -1f;
    t.keyHorizontalMargin = o.has("keyHorizontalMargin") ? (float) o.getDouble("keyHorizontalMargin") : -1f;
    t.labelBrightness = o.has("labelBrightness") ? o.getInt("labelBrightness") : -1;
    t.keyboardOpacity = o.has("keyboardOpacity") ? o.getInt("keyboardOpacity") : -1;
    t.keyOpacity = o.has("keyOpacity") ? o.getInt("keyOpacity") : -1;
    t.keyActivatedOpacity = o.has("keyActivatedOpacity") ? o.getInt("keyActivatedOpacity") : -1;
    t.backgroundImageBase64 = o.has("backgroundImageBase64")
        ? o.optString("backgroundImageBase64", null)
        : null;
    if (t.backgroundImageBase64 != null && t.backgroundImageBase64.isEmpty())
      t.backgroundImageBase64 = null;
    t.backgroundDim = Math.max(0, Math.min(100, o.optInt("backgroundDim", 25)));
    return t;
  }

  public static CustomTheme fromBuiltIn(Context ctx, int styleResId, String copyName) {
    ContextThemeWrapper wrapped = new ContextThemeWrapper(ctx, styleResId);
    Theme th = new Theme(wrapped, null);
    float density = ctx.getResources().getDisplayMetrics().density;
    android.content.res.TypedArray a = wrapped.getTheme().obtainStyledAttributes(
        new int[] { R.attr.colorKeyboard });
    int bg = a.getColor(0, th.colorNavBar);
    a.recycle();

    CustomTheme ct = new CustomTheme();
    ct.id = "custom_" + UUID.randomUUID().toString().substring(0, 8);
    ct.name = copyName;
    ct.isLightTheme = th.isLightNavBar;
    ct.colorKeyboard = bg;
    ct.hasKeyboardGradient = th.hasKeyboardGradient;
    ct.keyboardGradientStart = th.keyboardGradientStart;
    ct.keyboardGradientEnd = th.keyboardGradientEnd;
    ct.colorKey = th.colorKey;
    ct.colorKeyActivated = th.colorKeyActivated;
    ct.colorKeyAction = th.colorKeyAction;
    ct.colorKeySpaceBar = th.colorKeySpaceBar;
    ct.colorLabel = th.labelColor;
    ct.colorLabelPressed = th.pressedColor;
    ct.colorLabelActivated = th.activatedColor;
    ct.colorLabelLocked = th.lockedColor;
    ct.colorSubLabel = th.subLabelColor;
    ct.keyBorderColorLeft = th.keyBorderColorLeft;
    ct.keyBorderColorTop = th.keyBorderColorTop;
    ct.keyBorderColorRight = th.keyBorderColorRight;
    ct.keyBorderColorBottom = th.keyBorderColorBottom;
    ct.keyBorderRadiusDp = th.keyBorderRadius / density;
    ct.keyBorderWidthDp = th.keyBorderWidth / density;
    ct.keyBorderWidthActivatedDp = th.keyBorderWidthActivated / density;
    return ct;
  }

  public static List<CustomTheme> loadAll(SharedPreferences prefs) {
    List<CustomTheme> list = new ArrayList<CustomTheme>();
    if (prefs == null)
      return list;
    String raw = prefs.getString(PREF_KEY, null);
    if (raw == null || raw.isEmpty())
      return list;
    try {
      JSONArray arr = new JSONArray(raw);
      for (int i = 0; i < arr.length(); i++) {
        try {
          list.add(fromJson(arr.getJSONObject(i).toString(), null));
        } catch (Exception _e) {
        }
      }
    } catch (Exception _e) {
    }
    return list;
  }

  public static void saveAll(SharedPreferences prefs, List<CustomTheme> themes) {
    JSONArray arr = new JSONArray();
    for (CustomTheme t : themes) {
      try {
        arr.put(t.toJson());
      } catch (JSONException _e) {
      }
    }
    prefs.edit().putString(PREF_KEY, arr.toString()).apply();
  }

  public static CustomTheme findById(SharedPreferences prefs, String id) {
    if (id == null)
      return null;
    for (CustomTheme t : loadAll(prefs)) {
      if (id.equals(t.id))
        return t;
    }
    return null;
  }

  public static String encodeBitmapToBase64(Bitmap bmp) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    bmp.compress(Bitmap.CompressFormat.JPEG, 85, out);
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
  }

  public Bitmap decodeBackgroundBitmap() {
    if (backgroundImageBase64 == null || backgroundImageBase64.isEmpty())
      return null;
    try {
      byte[] bytes = Base64.decode(backgroundImageBase64, Base64.DEFAULT);
      return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
    } catch (Exception _e) {
      return null;
    }
  }

  public static void applyContainerBackground(View container, CustomTheme ct, int defaultOpacity) {
    if (container == null)
      return;
    if (ct != null) {
      int op = (ct.keyboardOpacity >= 0) ? (ct.keyboardOpacity * 255 / 100) : defaultOpacity;
      Bitmap bmp = ct.decodeBackgroundBitmap();
      if (bmp != null) {
        BackgroundDrawable bd = new BackgroundDrawable(bmp, ct.colorKeyboard, ct.backgroundDim, ct.isLightTheme);
        bd.setAlpha(op);
        container.setBackground(bd);
        return;
      }
      if (ct.hasKeyboardGradient)
      {
        GradientDrawable gd = new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{ ct.keyboardGradientStart, ct.keyboardGradientEnd });
        gd.setAlpha(op);
        container.setBackground(gd);
        return;
      }
      container.setBackgroundColor(ct.colorKeyboard);
      if (container.getBackground() != null)
        container.getBackground().mutate().setAlpha(op);
      return;
    }
    Drawable bg = container.getBackground();
    if (bg != null) {
      bg = bg.mutate();
      bg.setAlpha(defaultOpacity);
      container.setBackground(bg);
    }
  }

  public static final class BackgroundDrawable extends Drawable {
    private final Bitmap _bmp;
    private final int _fallbackColor;
    private final int _dimColor;
    private final int _dimAlpha;
    private final Paint _paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint _dimPaint = new Paint();
    private final Rect _src = new Rect();
    private final Rect _dst = new Rect();
    private int _alpha = 255;

    public BackgroundDrawable(Bitmap bmp, int fallbackColor, int dimPercent, boolean isLight) {
      _bmp = bmp;
      _fallbackColor = fallbackColor;
      _dimColor = isLight ? Color.WHITE : Color.BLACK;
      _dimAlpha = Math.max(0, Math.min(100, dimPercent)) * 255 / 100;
    }

    @Override
    public void draw(Canvas canvas) {
      Rect bounds = getBounds();
      if (bounds.width() <= 0 || bounds.height() <= 0)
        return;
      _dimPaint.setColor(_fallbackColor);
      _dimPaint.setAlpha(_alpha);
      canvas.drawRect(bounds, _dimPaint);

      if (_bmp != null && !_bmp.isRecycled()) {
        int bw = _bmp.getWidth();
        int bh = _bmp.getHeight();
        float viewRatio = (float) bounds.width() / bounds.height();
        float bmpRatio = (float) bw / bh;
        if (bmpRatio > viewRatio) {
          int cropW = Math.round(bh * viewRatio);
          int left = (bw - cropW) / 2;
          _src.set(left, 0, left + cropW, bh);
        } else {
          int cropH = Math.round(bw / viewRatio);
          int top = (bh - cropH) / 2;
          _src.set(0, top, bw, top + cropH);
        }
        _dst.set(bounds);
        _paint.setAlpha(_alpha);
        canvas.drawBitmap(_bmp, _src, _dst, _paint);
      }

      if (_dimAlpha > 0) {
        int effDimAlpha = (_dimAlpha * _alpha) / 255;
        _dimPaint.setColor(_dimColor);
        _dimPaint.setAlpha(effDimAlpha);
        canvas.drawRect(bounds, _dimPaint);
      }
    }

    @Override
    public void setAlpha(int alpha) {
      _alpha = Math.max(0, Math.min(255, alpha));
      invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
      _paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
      return PixelFormat.TRANSLUCENT;
    }
  }
}
