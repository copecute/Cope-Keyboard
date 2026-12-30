package com.copecute.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.InputType;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.copecute.keyboard.dict.Dictionaries;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Gboard-style Theme Picker with:
 * - Light / Dark mode pair switcher inside the screen
 * - Live rendered keyboard preview
 * - Responsive grid (3 columns on phones, more on wide screens)
 * - Custom theme copy, Visual+JSON editor, .cpkey import/export, and delete
 */
public class ThemePickerActivity extends Activity
{
  public static final String EXTRA_THEME_PREF_KEY = "theme_pref_key";
  private static final int REQ_IMPORT_CPKEY = 101;
  private static final int REQ_EXPORT_CPKEY = 102;
  private static final int REQ_EDIT_THEME = 103;

  private SharedPreferences _prefs;
  private FoldStateTracker _foldStateTracker;
  private Config _previewConfig;

  private FrameLayout _previewHost;
  private TextView _modeLightBtn;
  private TextView _modeDarkBtn;
  private TextView _selectedNameView;
  private TextView _copyBtn;
  private TextView _editBtn;
  private TextView _exportBtn;
  private TextView _deleteBtn;
  private TextView _customHeader;
  private LinearLayout _customList;
  private LinearLayout _builtinList;

  private String[] _builtinValues;
  private String[] _builtinEntries;
  private List<CustomTheme> _customThemes;
  private String _themePrefKey = "theme_light";
  private String _activeThemeKey;
  private String _pendingExportJson;

  private static final Config.IKeyEventHandler NOOP_HANDLER = new Config.IKeyEventHandler()
  {
    @Override public void key_down(KeyValue value, boolean is_swipe) {}
    @Override public void key_up(KeyValue value, Pointers.Modifiers mods) {}
    @Override public void mods_changed(Pointers.Modifiers mods) {}
    @Override public void suggestion_entered(String text) {}
  };

  @Override
  protected void attachBaseContext(android.content.Context newBase)
  {
    super.attachBaseContext(Utils.wrapAppLocale(newBase));
  }

  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    if (Utils.redirectToWelcomeIfNotReady(this))
      return;

    _prefs = PreferenceManager.getDefaultSharedPreferences(this);
    _foldStateTracker = new FoldStateTracker(this);
    _previewConfig = Config.createDetached(
        _prefs, getResources(), _foldStateTracker.isUnfolded(), Dictionaries.instance(this));
    _previewConfig.refresh_device_locale(getResources(), DeviceLocales.load(this));
    _previewConfig.handler = NOOP_HANDLER;

    setContentView(R.layout.theme_picker_activity);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.theme_picker_toolbar), true, false);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.theme_picker_scroll), false, true);

    _previewHost = (FrameLayout)findViewById(R.id.theme_picker_preview_host);
    _modeLightBtn = (TextView)findViewById(R.id.theme_picker_mode_light);
    _modeDarkBtn = (TextView)findViewById(R.id.theme_picker_mode_dark);
    _selectedNameView = (TextView)findViewById(R.id.theme_picker_selected_name);
    _copyBtn = (TextView)findViewById(R.id.theme_picker_copy_btn);
    _editBtn = (TextView)findViewById(R.id.theme_picker_edit_btn);
    _exportBtn = (TextView)findViewById(R.id.theme_picker_export_btn);
    _deleteBtn = (TextView)findViewById(R.id.theme_picker_delete_btn);
    _customHeader = (TextView)findViewById(R.id.theme_picker_custom_header);
    _customList = (LinearLayout)findViewById(R.id.theme_picker_custom_list);
    _builtinList = (LinearLayout)findViewById(R.id.theme_picker_builtin_list);

    String extraKey = getIntent().getStringExtra(EXTRA_THEME_PREF_KEY);
    if ("theme_dark".equals(extraKey) || "theme_light".equals(extraKey))
    {
      _themePrefKey = extraKey;
    }
    else
    {
      int nightMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
      _themePrefKey = ((nightMode & Configuration.UI_MODE_NIGHT_YES) != 0) ? "theme_dark" : "theme_light";
    }

    findViewById(R.id.theme_picker_back_btn).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { finish(); }
    });
    findViewById(R.id.theme_picker_import_btn).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { showImportDialog(); }
    });
    _modeLightBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { switchMode("theme_light"); }
    });
    _modeDarkBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { switchMode("theme_dark"); }
    });
    _copyBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { copyActiveTheme(); }
    });
    _editBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { editActiveCustomTheme(); }
    });
    _exportBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { exportActiveTheme(); }
    });
    _deleteBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { deleteActiveCustomTheme(); }
    });

    switchMode(_themePrefKey);
  }

  private void switchMode(String prefKey)
  {
    _themePrefKey = prefKey;
    boolean isDark = "theme_dark".equals(_themePrefKey);
    _modeLightBtn.setSelected(!isDark);
    _modeDarkBtn.setSelected(isDark);
    int selFg = getResources().getColor(R.color.ui_fab_fg);
    int norFg = getResources().getColor(R.color.ui_text_primary);
    _modeLightBtn.setTextColor(!isDark ? selFg : norFg);
    _modeDarkBtn.setTextColor(isDark ? selFg : norFg);

    _builtinValues = getResources().getStringArray(R.array.builtin_theme_values);
    _builtinEntries = getResources().getStringArray(R.array.builtin_theme_entries);
    String defVal = isDark ? "dark" : "light";
    _activeThemeKey = _prefs.getString(_themePrefKey, defVal);

    reloadLists();
    renderLivePreview();
  }

  private int computeGridColumns()
  {
    DisplayMetrics dm = getResources().getDisplayMetrics();
    float widthDp = dm.widthPixels / dm.density;
    return Math.max(3, Math.min(6, (int)(widthDp / 120f)));
  }

  private void reloadLists()
  {
    _customThemes = CustomTheme.loadAll(_prefs);
    int cols = computeGridColumns();

    _customList.removeAllViews();
    boolean hasCustom = !_customThemes.isEmpty();
    _customHeader.setVisibility(hasCustom ? View.VISIBLE : View.GONE);
    _customList.setVisibility(hasCustom ? View.VISIBLE : View.GONE);
    if (hasCustom)
    {
      List<View> customCards = new ArrayList<View>();
      for (CustomTheme ct : _customThemes)
      {
        String key = CustomTheme.THEME_PREFIX + ct.id;
        boolean selected = key.equals(_activeThemeKey);
        customCards.add(buildThemeCard(ct.name, ct, selected, key));
      }
      populateGrid(_customList, customCards, cols);
    }

    _builtinList.removeAllViews();
    List<View> builtinCards = new ArrayList<View>();
    for (int i = 0; i < _builtinValues.length; i++)
    {
      String key = _builtinValues[i];
      String label = _builtinEntries[i];
      int styleId = Config.getThemeId(getResources(), key);
      CustomTheme snap = CustomTheme.fromBuiltIn(this, styleId, label);
      boolean selected = key.equals(_activeThemeKey);
      builtinCards.add(buildThemeCard(label, snap, selected, key));
    }
    populateGrid(_builtinList, builtinCards, cols);
  }

  private void populateGrid(LinearLayout container, List<View> cards, int cols)
  {
    float d = getResources().getDisplayMetrics().density;
    int gap = (int)(8 * d);
    int total = cards.size();
    for (int i = 0; i < total; i += cols)
    {
      LinearLayout row = new LinearLayout(this);
      row.setOrientation(LinearLayout.HORIZONTAL);
      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      rlp.bottomMargin = gap;
      row.setLayoutParams(rlp);

      for (int c = 0; c < cols; c++)
      {
        int idx = i + c;
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (c > 0)
          clp.setMarginStart(gap);
        if (idx < total)
        {
          View card = cards.get(idx);
          card.setLayoutParams(clp);
          row.addView(card);
        }
        else
        {
          View spacer = new View(this);
          spacer.setLayoutParams(clp);
          row.addView(spacer);
        }
      }
      container.addView(row);
    }
  }

  private View buildThemeCard(String title, CustomTheme snap, boolean selected, final String themeKey)
  {
    float d = getResources().getDisplayMetrics().density;
    LinearLayout card = new LinearLayout(this);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setBackgroundResource(R.drawable.ui_card_bg);
    int pad = (int)(8 * d);
    card.setPadding(pad, pad, pad, pad);

    // Mini keyboard thumbnail
    FrameLayout thumbFrame = new FrameLayout(this);
    thumbFrame.setLayoutParams(new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, (int)(56 * d)));
    CustomTheme.applyContainerBackground(thumbFrame, snap, 255);

    LinearLayout keysRow = new LinearLayout(this);
    keysRow.setOrientation(LinearLayout.HORIZONTAL);
    keysRow.setGravity(Gravity.CENTER);
    keysRow.setPadding((int)(4 * d), (int)(6 * d), (int)(4 * d), (int)(6 * d));
    String[] sampleLetters = new String[]{"Q", "W", "E"};
    for (int k = 0; k < sampleLetters.length; k++)
    {
      TextView keyTv = new TextView(this);
      keyTv.setText(sampleLetters[k]);
      keyTv.setGravity(Gravity.CENTER);
      keyTv.setTextSize(11f);
      keyTv.setTypeface(null, android.graphics.Typeface.BOLD);
      keyTv.setBackgroundColor(snap.colorKey);
      keyTv.setTextColor(snap.colorLabel);
      LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, (int)(26 * d), 1f);
      if (k > 0)
        klp.setMarginStart((int)(3 * d));
      keyTv.setLayoutParams(klp);
      keysRow.addView(keyTv);
    }
    thumbFrame.addView(keysRow);

    if (selected)
    {
      TextView check = new TextView(this);
      check.setText("✓");
      check.setTextSize(11f);
      check.setTypeface(null, android.graphics.Typeface.BOLD);
      check.setTextColor(getResources().getColor(R.color.ui_fab_fg));
      check.setBackgroundColor(getResources().getColor(R.color.ui_accent));
      check.setGravity(Gravity.CENTER);
      FrameLayout.LayoutParams chkLp = new FrameLayout.LayoutParams((int)(18 * d), (int)(18 * d));
      chkLp.gravity = Gravity.TOP | Gravity.END;
      check.setLayoutParams(chkLp);
      thumbFrame.addView(check);
    }
    card.addView(thumbFrame);

    TextView tv = new TextView(this);
    tv.setText(title);
    tv.setTextSize(12f);
    tv.setMaxLines(1);
    tv.setEllipsize(TextUtils.TruncateAt.END);
    tv.setGravity(Gravity.CENTER);
    tv.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
    tv.setTextColor(getResources().getColor(selected ? R.color.ui_accent : R.color.ui_text_primary));
    LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    tvLp.topMargin = (int)(6 * d);
    tv.setLayoutParams(tvLp);
    card.addView(tv);

    card.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        selectTheme(themeKey);
      }
    });
    return card;
  }

  private void selectTheme(String themeKey)
  {
    _activeThemeKey = themeKey;
    _prefs.edit().putString(_themePrefKey, themeKey).apply();
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(this, _prefs);
    reloadLists();
    renderLivePreview();
  }

  private CustomTheme getActiveCustomTheme()
  {
    if (_activeThemeKey != null && _activeThemeKey.startsWith(CustomTheme.THEME_PREFIX))
    {
      String id = _activeThemeKey.substring(CustomTheme.THEME_PREFIX.length());
      for (CustomTheme ct : _customThemes)
        if (id.equals(ct.id))
          return ct;
    }
    return null;
  }

  private String getActiveThemeDisplayName()
  {
    CustomTheme ct = getActiveCustomTheme();
    if (ct != null)
      return ct.name;
    for (int i = 0; i < _builtinValues.length; i++)
      if (_builtinValues[i].equals(_activeThemeKey))
        return _builtinEntries[i];
    return _activeThemeKey;
  }

  private void renderLivePreview()
  {
    _previewConfig.refresh(getResources(), _foldStateTracker.isUnfolded(), Dictionaries.instance(this));
    _selectedNameView.setText(getActiveThemeDisplayName());
    CustomTheme activeCustom = getActiveCustomTheme();
    boolean isCustom = (activeCustom != null);
    _editBtn.setVisibility(isCustom ? View.VISIBLE : View.GONE);
    _deleteBtn.setVisibility(isCustom ? View.VISIBLE : View.GONE);

    int styleId = (activeCustom != null)
        ? (activeCustom.isLightTheme ? R.style.Light : R.style.Dark)
        : Config.getThemeId(getResources(), _activeThemeKey);

    _previewHost.removeAllViews();
    ViewGroup container = (ViewGroup)View.inflate(
        new ContextThemeWrapper(this, styleId),
        R.layout.keyboard, null);
    View candidates = container.findViewById(R.id.candidates_view);
    if (candidates != null)
      candidates.setVisibility(View.GONE);
    Keyboard2View kv = (Keyboard2View)container.findViewById(R.id.keyboard_view);
    kv.setConfig(_previewConfig);
    kv.setThemeOverride(styleId, activeCustom);
    kv.setHandler(NOOP_HANDLER);
    kv.setIgnoreWindowInsets(true);
    kv.setKeyboard(_previewConfig.current_layout());
    CustomTheme.applyContainerBackground(container, activeCustom, _previewConfig.keyboardOpacity);
    _previewHost.addView(container);
  }

  private void copyActiveTheme()
  {
    CustomTheme activeCustom = getActiveCustomTheme();
    CustomTheme copy;
    if (activeCustom != null)
    {
      try
      {
        copy = CustomTheme.fromJson(activeCustom.toPrettyJson(), null);
        copy.id = "custom_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        copy.name = activeCustom.name + " (Copy)";
      }
      catch (Exception e) { return; }
    }
    else
    {
      int styleId = Config.getThemeId(getResources(), _activeThemeKey);
      copy = CustomTheme.fromBuiltIn(this, styleId, getActiveThemeDisplayName() + " (Custom)");
    }
    _customThemes.add(0, copy);
    CustomTheme.saveAll(_prefs, _customThemes);
    selectTheme(CustomTheme.THEME_PREFIX + copy.id);
    editActiveCustomTheme();
  }

  private void editActiveCustomTheme()
  {
    final CustomTheme ct = getActiveCustomTheme();
    if (ct == null)
      return;
    Intent i = new Intent(this, CustomThemeEditorActivity.class);
    i.putExtra(CustomThemeEditorActivity.EXTRA_THEME_ID, ct.id);
    startActivityForResult(i, REQ_EDIT_THEME);
  }

  private void deleteActiveCustomTheme()
  {
    final CustomTheme ct = getActiveCustomTheme();
    if (ct == null)
      return;
    new AlertDialog.Builder(this)
      .setMessage(getString(R.string.theme_picker_delete_confirm, ct.name))
      .setPositiveButton(R.string.theme_picker_delete, new DialogInterface.OnClickListener() {
        @Override
        public void onClick(DialogInterface dialog, int which)
        {
          for (int i = _customThemes.size() - 1; i >= 0; i--)
          {
            if (ct.id.equals(_customThemes.get(i).id))
              _customThemes.remove(i);
          }
          CustomTheme.saveAll(_prefs, _customThemes);
          selectTheme("theme_dark".equals(_themePrefKey) ? "dark" : "light");
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  private void exportActiveTheme()
  {
    CustomTheme ct = getActiveCustomTheme();
    if (ct == null)
    {
      int styleId = Config.getThemeId(getResources(), _activeThemeKey);
      ct = CustomTheme.fromBuiltIn(this, styleId, getActiveThemeDisplayName());
    }
    final String json;
    try { json = ct.toPrettyJson(); }
    catch (Exception e) { return; }
    _pendingExportJson = json;
    final String fileName = ct.name.replaceAll("[^a-zA-Z0-9_-]", "_") + ".cpkey";

    final EditText view = new EditText(this);
    view.setText(json);
    view.setTypeface(android.graphics.Typeface.MONOSPACE);
    view.setTextSize(12f);
    view.setKeyListener(null);

    new AlertDialog.Builder(this)
      .setTitle(R.string.theme_picker_export_title)
      .setView(view)
      .setPositiveButton(R.string.theme_picker_copy_clipboard, new DialogInterface.OnClickListener() {
        @Override
        public void onClick(DialogInterface dialog, int which)
        {
          ClipboardManager cm = (ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
          if (cm != null)
            cm.setPrimaryClip(ClipData.newPlainText("CopeKeyboardTheme", json));
          Toast.makeText(ThemePickerActivity.this, R.string.theme_picker_copied_clipboard, Toast.LENGTH_SHORT).show();
        }
      })
      .setNeutralButton(R.string.theme_picker_save_file, new DialogInterface.OnClickListener() {
        @Override
        public void onClick(DialogInterface dialog, int which)
        {
          Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
          i.addCategory(Intent.CATEGORY_OPENABLE);
          i.setType("application/octet-stream");
          i.putExtra(Intent.EXTRA_TITLE, fileName);
          startActivityForResult(i, REQ_EXPORT_CPKEY);
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  private void showImportDialog()
  {
    final EditText edit = new EditText(this);
    edit.setHint(R.string.theme_picker_json_hint);
    edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    edit.setTypeface(android.graphics.Typeface.MONOSPACE);
    edit.setTextSize(12f);
    edit.setMinLines(8);
    edit.setMaxLines(16);
    edit.setGravity(Gravity.TOP | Gravity.START);

    new AlertDialog.Builder(this)
      .setTitle(R.string.theme_picker_import_title)
      .setView(edit)
      .setPositiveButton(R.string.theme_picker_apply, new DialogInterface.OnClickListener() {
        @Override
        public void onClick(DialogInterface dialog, int which)
        {
          importThemeCode(edit.getText().toString());
        }
      })
      .setNeutralButton(R.string.theme_picker_pick_file, new DialogInterface.OnClickListener() {
        @Override
        public void onClick(DialogInterface dialog, int which)
        {
          Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
          i.addCategory(Intent.CATEGORY_OPENABLE);
          i.setType("*/*");
          startActivityForResult(i, REQ_IMPORT_CPKEY);
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  private void importThemeCode(String raw)
  {
    try
    {
      CustomTheme ct = CustomTheme.fromJson(raw, null);
      ct.id = "custom_" + java.util.UUID.randomUUID().toString().substring(0, 8);
      _customThemes.add(0, ct);
      CustomTheme.saveAll(_prefs, _customThemes);
      selectTheme(CustomTheme.THEME_PREFIX + ct.id);
      Toast.makeText(this, R.string.theme_picker_imported, Toast.LENGTH_SHORT).show();
    }
    catch (Exception e)
    {
      Toast.makeText(this,
          getString(R.string.theme_picker_invalid_json, e.getMessage()),
          Toast.LENGTH_LONG).show();
    }
  }

  @Override
  protected void onActivityResult(int requestCode, int resultCode, Intent data)
  {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode == REQ_EDIT_THEME)
    {
      reloadLists();
      renderLivePreview();
      return;
    }
    if (resultCode != RESULT_OK || data == null || data.getData() == null)
      return;
    Uri uri = data.getData();
    if (requestCode == REQ_IMPORT_CPKEY)
    {
      try
      {
        String text = Utils.read_all_utf8(getContentResolver().openInputStream(uri));
        importThemeCode(text);
      }
      catch (Exception e)
      {
        Toast.makeText(this,
            getString(R.string.theme_picker_invalid_json, e.getMessage()),
            Toast.LENGTH_LONG).show();
      }
    }
    else if (requestCode == REQ_EXPORT_CPKEY && _pendingExportJson != null)
    {
      try (OutputStream out = getContentResolver().openOutputStream(uri))
      {
        if (out != null)
          out.write(_pendingExportJson.getBytes("UTF-8"));
        Toast.makeText(this, R.string.theme_picker_saved, Toast.LENGTH_SHORT).show();
      }
      catch (Exception e)
      {
        Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
      }
    }
  }

  @Override
  protected void onDestroy()
  {
    if (_foldStateTracker != null)
      _foldStateTracker.close();
    super.onDestroy();
  }
}
