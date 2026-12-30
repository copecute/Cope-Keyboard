package com.copecute.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.copecute.keyboard.dict.Dictionaries;
import java.io.InputStream;
import java.util.List;

/**
 * Dedicated Visual + JSON editor for custom themes with live rendered
 * keyboard preview and interactive ARGB color picker.
 */
public class CustomThemeEditorActivity extends Activity
{
  public static final String EXTRA_THEME_ID = "theme_id";
  private static final int REQ_PICK_BG_IMAGE = 201;

  private SharedPreferences _prefs;
  private FoldStateTracker _foldStateTracker;
  private Config _previewConfig;
  private CustomTheme _workingTheme;
  private String _themeId;

  private FrameLayout _previewHost;
  private TextView _tabVisual;
  private TextView _tabJson;
  private View _visualScroll;
  private LinearLayout _visualContainer;
  private View _jsonContainer;
  private EditText _jsonInput;

  private boolean _isJsonTab = false;
  private boolean _suppressTextWatcher = false;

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
    _themeId = getIntent().getStringExtra(EXTRA_THEME_ID);
    CustomTheme found = CustomTheme.findById(_prefs, _themeId);
    if (found == null)
    {
      finish();
      return;
    }
    try
    {
      _workingTheme = CustomTheme.fromJson(found.toPrettyJson(), found.id);
    }
    catch (Exception e)
    {
      finish();
      return;
    }

    _foldStateTracker = new FoldStateTracker(this);
    _previewConfig = Config.createDetached(
        _prefs, getResources(), _foldStateTracker.isUnfolded(), Dictionaries.instance(this));
    _previewConfig.refresh_device_locale(getResources(), DeviceLocales.load(this));
    _previewConfig.handler = NOOP_HANDLER;

    setContentView(R.layout.custom_theme_editor_activity);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.theme_editor_toolbar), true, false);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.theme_editor_visual_scroll), false, true);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.theme_editor_json_container), false, true);

    _previewHost = (FrameLayout)findViewById(R.id.theme_editor_preview_host);
    _tabVisual = (TextView)findViewById(R.id.theme_editor_tab_visual);
    _tabJson = (TextView)findViewById(R.id.theme_editor_tab_json);
    _visualScroll = findViewById(R.id.theme_editor_visual_scroll);
    _visualContainer = (LinearLayout)findViewById(R.id.theme_editor_visual_container);
    _jsonContainer = findViewById(R.id.theme_editor_json_container);
    _jsonInput = (EditText)findViewById(R.id.theme_editor_json_input);

    findViewById(R.id.theme_editor_back_btn).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { finish(); }
    });
    findViewById(R.id.theme_editor_save_btn).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { saveAndFinish(); }
    });
    _tabVisual.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { switchTab(false); }
    });
    _tabJson.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { switchTab(true); }
    });

    _jsonInput.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
      @Override
      public void afterTextChanged(Editable s)
      {
        if (_suppressTextWatcher || !_isJsonTab)
          return;
        try
        {
          _workingTheme = CustomTheme.fromJson(s.toString(), _themeId);
          renderPreview();
        }
        catch (Exception _ignored) {}
      }
    });

    buildVisualControls();
    switchTab(false);
    renderPreview();
  }

  private void switchTab(boolean toJson)
  {
    if (toJson)
    {
      try
      {
        _suppressTextWatcher = true;
        _jsonInput.setText(_workingTheme.toPrettyJson());
        _suppressTextWatcher = false;
      }
      catch (Exception _e) {}
    }
    else if (_isJsonTab)
    {
      try
      {
        _workingTheme = CustomTheme.fromJson(_jsonInput.getText().toString(), _themeId);
        buildVisualControls();
        renderPreview();
      }
      catch (Exception e)
      {
        Toast.makeText(this,
            getString(R.string.theme_picker_invalid_json, e.getMessage()),
            Toast.LENGTH_SHORT).show();
        return;
      }
    }

    _isJsonTab = toJson;
    _visualScroll.setVisibility(toJson ? View.GONE : View.VISIBLE);
    _jsonContainer.setVisibility(toJson ? View.VISIBLE : View.GONE);

    _tabVisual.setSelected(!toJson);
    _tabJson.setSelected(toJson);
    int selFg = getResources().getColor(R.color.ui_fab_fg);
    int norFg = getResources().getColor(R.color.ui_text_primary);
    _tabVisual.setTextColor(!toJson ? selFg : norFg);
    _tabJson.setTextColor(toJson ? selFg : norFg);
  }

  private void saveAndFinish()
  {
    if (_isJsonTab)
    {
      try
      {
        _workingTheme = CustomTheme.fromJson(_jsonInput.getText().toString(), _themeId);
      }
      catch (Exception e)
      {
        Toast.makeText(this,
            getString(R.string.theme_picker_invalid_json, e.getMessage()),
            Toast.LENGTH_LONG).show();
        return;
      }
    }

    List<CustomTheme> all = CustomTheme.loadAll(_prefs);
    boolean replaced = false;
    for (int i = 0; i < all.size(); i++)
    {
      if (_themeId.equals(all.get(i).id))
      {
        all.set(i, _workingTheme);
        replaced = true;
        break;
      }
    }
    if (!replaced)
      all.add(0, _workingTheme);
    CustomTheme.saveAll(_prefs, all);
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(this, _prefs);
    Toast.makeText(this, R.string.theme_picker_saved, Toast.LENGTH_SHORT).show();
    setResult(RESULT_OK);
    finish();
  }

  private void renderPreview()
  {
    _previewConfig.refresh(getResources(), _foldStateTracker.isUnfolded(), Dictionaries.instance(this));
    int styleId = _workingTheme.isLightTheme ? R.style.Light : R.style.Dark;
    _previewHost.removeAllViews();
    ViewGroup container = (ViewGroup)View.inflate(
        new ContextThemeWrapper(this, styleId), R.layout.keyboard, null);
    View candidates = container.findViewById(R.id.candidates_view);
    if (candidates != null)
      candidates.setVisibility(View.GONE);
    Keyboard2View kv = (Keyboard2View)container.findViewById(R.id.keyboard_view);
    kv.setConfig(_previewConfig);
    kv.setThemeOverride(styleId, _workingTheme);
    kv.setHandler(NOOP_HANDLER);
    kv.setIgnoreWindowInsets(true);
    kv.setKeyboard(_previewConfig.current_layout());
    CustomTheme.applyContainerBackground(container, _workingTheme, _previewConfig.keyboardOpacity);
    _previewHost.addView(container);
  }

  private void buildVisualControls()
  {
    _visualContainer.removeAllViews();
    float d = getResources().getDisplayMetrics().density;

    // Name input card
    LinearLayout metaCard = makeCard(d);
    final EditText nameEdit = new EditText(this);
    nameEdit.setText(_workingTheme.name);
    nameEdit.setHint(R.string.theme_picker_name_hint);
    nameEdit.setSingleLine(true);
    nameEdit.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
      @Override
      public void afterTextChanged(Editable s)
      {
        String n = s.toString().trim();
        if (!n.isEmpty())
          _workingTheme.name = n;
      }
    });
    metaCard.addView(nameEdit);

    Switch lightSw = new Switch(this);
    lightSw.setText(R.string.theme_editor_light_mode);
    lightSw.setChecked(_workingTheme.isLightTheme);
    lightSw.setPadding(0, (int)(10 * d), 0, (int)(6 * d));
    lightSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      @Override
      public void onCheckedChanged(CompoundButton buttonView, boolean isChecked)
      {
        _workingTheme.isLightTheme = isChecked;
        renderPreview();
      }
    });
    metaCard.addView(lightSw);

    Switch gradSw = new Switch(this);
    gradSw.setText(R.string.theme_editor_gradient);
    gradSw.setChecked(_workingTheme.hasKeyboardGradient);
    gradSw.setPadding(0, (int)(6 * d), 0, 0);
    gradSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
      @Override
      public void onCheckedChanged(CompoundButton buttonView, boolean isChecked)
      {
        _workingTheme.hasKeyboardGradient = isChecked;
        if (isChecked && _workingTheme.keyboardGradientStart == 0 && _workingTheme.keyboardGradientEnd == 0)
        {
          _workingTheme.keyboardGradientStart = _workingTheme.colorKeyboard;
          _workingTheme.keyboardGradientEnd = _workingTheme.colorKeyboard;
        }
        buildVisualControls();
        renderPreview();
      }
    });
    metaCard.addView(gradSw);
    _visualContainer.addView(metaCard);

    // Background image & dim card
    LinearLayout bgCard = makeCard(d);
    TextView bgTitle = new TextView(this);
    bgTitle.setText(R.string.theme_bg_image_title);
    bgTitle.setTextColor(getResources().getColor(R.color.ui_text_primary));
    bgTitle.setTextSize(14f);
    bgTitle.setTypeface(null, android.graphics.Typeface.BOLD);
    bgCard.addView(bgTitle);

    LinearLayout bgBtnRow = new LinearLayout(this);
    bgBtnRow.setOrientation(LinearLayout.HORIZONTAL);
    bgBtnRow.setPadding(0, (int)(8 * d), 0, (int)(6 * d));

    Button pickBgBtn = new Button(this);
    pickBgBtn.setText(R.string.theme_bg_image_pick);
    pickBgBtn.setAllCaps(false);
    pickBgBtn.setBackgroundResource(R.drawable.ui_button_secondary_bg);
    pickBgBtn.setTextColor(getResources().getColor(R.color.ui_accent_text));
    pickBgBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    pickBgBtn.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, REQ_PICK_BG_IMAGE);
      }
    });
    bgBtnRow.addView(pickBgBtn);

    if (_workingTheme.backgroundImageBase64 != null && !_workingTheme.backgroundImageBase64.isEmpty())
    {
      Button rmBgBtn = new Button(this);
      rmBgBtn.setText(R.string.theme_bg_image_remove);
      rmBgBtn.setAllCaps(false);
      rmBgBtn.setBackgroundResource(R.drawable.ui_button_secondary_bg);
      rmBgBtn.setTextColor(0xFFDC2626);
      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
      rlp.setMarginStart((int)(8 * d));
      rmBgBtn.setLayoutParams(rlp);
      rmBgBtn.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          _workingTheme.backgroundImageBase64 = null;
          buildVisualControls();
          renderPreview();
        }
      });
      bgBtnRow.addView(rmBgBtn);
    }
    bgCard.addView(bgBtnRow);

    final TextView dimTv = new TextView(this);
    dimTv.setTextColor(getResources().getColor(R.color.ui_text_primary));
    dimTv.setTextSize(14f);
    dimTv.setText(getString(R.string.theme_bg_dim_title) + ": " + _workingTheme.backgroundDim + "%");
    bgCard.addView(dimTv);

    SeekBar dimBar = new SeekBar(this);
    dimBar.setMax(100);
    dimBar.setProgress(_workingTheme.backgroundDim);
    dimBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override
      public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser)
      {
        _workingTheme.backgroundDim = progress;
        dimTv.setText(getString(R.string.theme_bg_dim_title) + ": " + progress + "%");
        if (fromUser)
          renderPreview();
      }
      @Override public void onStartTrackingTouch(SeekBar seekBar) {}
      @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    });
    bgCard.addView(dimBar);
    _visualContainer.addView(bgCard);

    // Background & key colors card
    LinearLayout colorsCard = makeCard(d);
    addColorRow(colorsCard, d, R.string.theme_color_keyboard, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorKeyboard; }
      @Override public void set(int c) { _workingTheme.colorKeyboard = c; }
    });
    if (_workingTheme.hasKeyboardGradient)
    {
      addColorRow(colorsCard, d, R.string.theme_color_grad_start, new ColorAccessor() {
        @Override public int get() { return _workingTheme.keyboardGradientStart; }
        @Override public void set(int c) { _workingTheme.keyboardGradientStart = c; }
      });
      addColorRow(colorsCard, d, R.string.theme_color_grad_end, new ColorAccessor() {
        @Override public int get() { return _workingTheme.keyboardGradientEnd; }
        @Override public void set(int c) { _workingTheme.keyboardGradientEnd = c; }
      });
    }
    addColorRow(colorsCard, d, R.string.theme_color_key, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorKey; }
      @Override public void set(int c) { _workingTheme.colorKey = c; }
    });
    addColorRow(colorsCard, d, R.string.theme_color_key_activated, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorKeyActivated; }
      @Override public void set(int c) { _workingTheme.colorKeyActivated = c; }
    });
    addColorRow(colorsCard, d, R.string.theme_color_key_action, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorKeyAction; }
      @Override public void set(int c) { _workingTheme.colorKeyAction = c; }
    });
    addColorRow(colorsCard, d, R.string.theme_color_spacebar, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorKeySpaceBar; }
      @Override public void set(int c) { _workingTheme.colorKeySpaceBar = c; }
    });
    _visualContainer.addView(colorsCard);

    // Label colors card
    LinearLayout labelsCard = makeCard(d);
    addColorRow(labelsCard, d, R.string.theme_color_label, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorLabel; }
      @Override public void set(int c) { _workingTheme.colorLabel = c; }
    });
    addColorRow(labelsCard, d, R.string.theme_color_label_pressed, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorLabelPressed; }
      @Override public void set(int c) { _workingTheme.colorLabelPressed = c; }
    });
    addColorRow(labelsCard, d, R.string.theme_color_label_activated, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorLabelActivated; }
      @Override public void set(int c) { _workingTheme.colorLabelActivated = c; }
    });
    addColorRow(labelsCard, d, R.string.theme_color_label_locked, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorLabelLocked; }
      @Override public void set(int c) { _workingTheme.colorLabelLocked = c; }
    });
    addColorRow(labelsCard, d, R.string.theme_color_sublabel, new ColorAccessor() {
      @Override public int get() { return _workingTheme.colorSubLabel; }
      @Override public void set(int c) { _workingTheme.colorSubLabel = c; }
    });
    _visualContainer.addView(labelsCard);

    // Border colors & dimensions card
    LinearLayout borderCard = makeCard(d);
    addColorRow(borderCard, d, R.string.theme_color_border_left, new ColorAccessor() {
      @Override public int get() { return _workingTheme.keyBorderColorLeft; }
      @Override public void set(int c) { _workingTheme.keyBorderColorLeft = c; }
    });
    addColorRow(borderCard, d, R.string.theme_color_border_top, new ColorAccessor() {
      @Override public int get() { return _workingTheme.keyBorderColorTop; }
      @Override public void set(int c) { _workingTheme.keyBorderColorTop = c; }
    });
    addColorRow(borderCard, d, R.string.theme_color_border_right, new ColorAccessor() {
      @Override public int get() { return _workingTheme.keyBorderColorRight; }
      @Override public void set(int c) { _workingTheme.keyBorderColorRight = c; }
    });
    addColorRow(borderCard, d, R.string.theme_color_border_bottom, new ColorAccessor() {
      @Override public int get() { return _workingTheme.keyBorderColorBottom; }
      @Override public void set(int c) { _workingTheme.keyBorderColorBottom = c; }
    });

    addFloatSlider(borderCard, d, R.string.theme_editor_border_radius, 0f, 24f, 0.5f, new FloatAccessor() {
      @Override public float get() { return _workingTheme.keyBorderRadiusDp; }
      @Override public void set(float v) { _workingTheme.keyBorderRadiusDp = v; }
    });
    addFloatSlider(borderCard, d, R.string.theme_editor_border_width, 0f, 5f, 0.1f, new FloatAccessor() {
      @Override public float get() { return _workingTheme.keyBorderWidthDp; }
      @Override public void set(float v) { _workingTheme.keyBorderWidthDp = v; }
    });
    addFloatSlider(borderCard, d, R.string.theme_editor_border_width_act, 0f, 5f, 0.1f, new FloatAccessor() {
      @Override public float get() { return _workingTheme.keyBorderWidthActivatedDp; }
      @Override public void set(float v) { _workingTheme.keyBorderWidthActivatedDp = v; }
    });
    _visualContainer.addView(borderCard);
  }

  private LinearLayout makeCard(float d)
  {
    LinearLayout card = new LinearLayout(this);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setBackgroundResource(R.drawable.ui_card_bg);
    int pad = (int)(14 * d);
    card.setPadding(pad, pad, pad, pad);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = (int)(12 * d);
    card.setLayoutParams(lp);
    return card;
  }

  private void addColorRow(LinearLayout parent, float d, int titleRes, final ColorAccessor accessor)
  {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    int padV = (int)(8 * d);
    row.setPadding(0, padV, 0, padV);

    TextView label = new TextView(this);
    label.setText(titleRes);
    label.setTextColor(getResources().getColor(R.color.ui_text_primary));
    label.setTextSize(14f);
    label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    row.addView(label);

    final TextView hexTv = new TextView(this);
    hexTv.setText(CustomTheme.toHexColor(accessor.get()));
    hexTv.setTextColor(getResources().getColor(R.color.ui_text_secondary));
    hexTv.setTextSize(12f);
    hexTv.setTypeface(android.graphics.Typeface.MONOSPACE);
    hexTv.setPadding(0, 0, (int)(10 * d), 0);
    row.addView(hexTv);

    final View swatch = new View(this);
    swatch.setBackgroundColor(accessor.get());
    swatch.setLayoutParams(new LinearLayout.LayoutParams((int)(36 * d), (int)(26 * d)));
    row.addView(swatch);

    row.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        showColorPickerDialog(titleRes, accessor.get(), new ColorChosenListener() {
          @Override
          public void onColorChosen(int color)
          {
            accessor.set(color);
            swatch.setBackgroundColor(color);
            hexTv.setText(CustomTheme.toHexColor(color));
            renderPreview();
          }
        });
      }
    });
    parent.addView(row);
  }

  private void addFloatSlider(
      LinearLayout parent, float d, int titleRes,
      final float min, final float max, final float step, final FloatAccessor accessor)
  {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(0, (int)(8 * d), 0, (int)(4 * d));

    final TextView tv = new TextView(this);
    tv.setTextColor(getResources().getColor(R.color.ui_text_primary));
    tv.setTextSize(14f);
    tv.setText(getString(titleRes) + ": " + String.format("%.1fdp", accessor.get()));
    box.addView(tv);

    SeekBar sb = new SeekBar(this);
    int steps = Math.round((max - min) / step);
    sb.setMax(steps);
    int cur = Math.round((accessor.get() - min) / step);
    sb.setProgress(Math.max(0, Math.min(steps, cur)));
    sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override
      public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser)
      {
        float v = min + progress * step;
        accessor.set(v);
        tv.setText(getString(titleRes) + ": " + String.format("%.1fdp", v));
        if (fromUser)
          renderPreview();
      }
      @Override public void onStartTrackingTouch(SeekBar seekBar) {}
      @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    });
    box.addView(sb);
    parent.addView(box);
  }

  private void showColorPickerDialog(int titleRes, int initialColor, final ColorChosenListener cb)
  {
    float d = getResources().getDisplayMetrics().density;
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    int pad = (int)(16 * d);
    root.setPadding(pad, pad, pad, pad);

    final View preview = new View(this);
    preview.setBackgroundColor(initialColor);
    preview.setLayoutParams(new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, (int)(44 * d)));
    root.addView(preview);

    final EditText hexInput = new EditText(this);
    hexInput.setText(CustomTheme.toHexColor(initialColor));
    hexInput.setTypeface(android.graphics.Typeface.MONOSPACE);
    hexInput.setSingleLine(true);
    root.addView(hexInput);

    final int[] argb = new int[]{
      Color.alpha(initialColor),
      Color.red(initialColor),
      Color.green(initialColor),
      Color.blue(initialColor)
    };
    final SeekBar[] bars = new SeekBar[4];
    final String[] labels = new String[]{"A", "R", "G", "B"};
    final boolean[] updating = new boolean[]{false};

    for (int i = 0; i < 4; i++)
    {
      final int idx = i;
      LinearLayout row = new LinearLayout(this);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      TextView lbl = new TextView(this);
      lbl.setText(labels[idx]);
      lbl.setWidth((int)(24 * d));
      row.addView(lbl);

      SeekBar sb = new SeekBar(this);
      sb.setMax(255);
      sb.setProgress(argb[idx]);
      sb.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
      sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser)
        {
          argb[idx] = progress;
          if (!updating[0])
          {
            int c = Color.argb(argb[0], argb[1], argb[2], argb[3]);
            preview.setBackgroundColor(c);
            updating[0] = true;
            hexInput.setText(CustomTheme.toHexColor(c));
            updating[0] = false;
          }
        }
        @Override public void onStartTrackingTouch(SeekBar seekBar) {}
        @Override public void onStopTrackingTouch(SeekBar seekBar) {}
      });
      bars[idx] = sb;
      row.addView(sb);
      root.addView(row);
    }

    // Quick preset swatches
    int[] presets = new int[]{
      0xFFFFFFFF, 0xFFE0E0E0, 0xFF8E959E, 0xFF333333, 0xFF1B1B1B, 0xFF000000,
      0xFF2563EB, 0xFF0B66E4, 0xFF34C759, 0xFFEF4444, 0xFFF59E0B, 0xFF8B5CF6
    };
    LinearLayout swatches = new LinearLayout(this);
    swatches.setOrientation(LinearLayout.HORIZONTAL);
    swatches.setPadding(0, (int)(8 * d), 0, 0);
    for (final int pColor : presets)
    {
      View sw = new View(this);
      sw.setBackgroundColor(pColor);
      LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, (int)(26 * d), 1f);
      slp.setMargins((int)(2 * d), 0, (int)(2 * d), 0);
      sw.setLayoutParams(slp);
      sw.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          hexInput.setText(CustomTheme.toHexColor(pColor));
        }
      });
      swatches.addView(sw);
    }
    root.addView(swatches);

    hexInput.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
      @Override
      public void afterTextChanged(Editable s)
      {
        if (updating[0])
          return;
        try
        {
          int c = Color.parseColor(s.toString().trim());
          preview.setBackgroundColor(c);
          updating[0] = true;
          bars[0].setProgress(Color.alpha(c));
          bars[1].setProgress(Color.red(c));
          bars[2].setProgress(Color.green(c));
          bars[3].setProgress(Color.blue(c));
          updating[0] = false;
        }
        catch (Exception _ignored) {}
      }
    });

    new AlertDialog.Builder(this)
      .setTitle(titleRes)
      .setView(root)
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
        @Override
        public void onClick(DialogInterface dialog, int which)
        {
          int c = Color.argb(argb[0], argb[1], argb[2], argb[3]);
          try { c = Color.parseColor(hexInput.getText().toString().trim()); }
          catch (Exception _ignored) {}
          cb.onColorChosen(c);
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  private interface ColorAccessor { int get(); void set(int c); }
  private interface ColorChosenListener { void onColorChosen(int c); }
  private interface FloatAccessor { float get(); void set(float v); }

  @Override
  protected void onActivityResult(int requestCode, int resultCode, Intent data)
  {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode == REQ_PICK_BG_IMAGE && resultCode == RESULT_OK
        && data != null && data.getData() != null)
    {
      openCropDialog(data.getData());
    }
  }

  private void openCropDialog(Uri imageUri)
  {
    Bitmap decoded = null;
    try (InputStream is = getContentResolver().openInputStream(imageUri))
    {
      if (is != null)
      {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = 1;
        decoded = BitmapFactory.decodeStream(is, null, opts);
      }
    }
    catch (Exception _e) {}
    if (decoded == null)
    {
      Toast.makeText(this, "Could not load image", Toast.LENGTH_SHORT).show();
      return;
    }

    // Scale down huge bitmaps to keep memory & Base64 fast
    int maxDim = 1600;
    if (decoded.getWidth() > maxDim || decoded.getHeight() > maxDim)
    {
      float s = Math.min((float)maxDim / decoded.getWidth(), (float)maxDim / decoded.getHeight());
      decoded = Bitmap.createScaledBitmap(
          decoded,
          Math.max(1, Math.round(decoded.getWidth() * s)),
          Math.max(1, Math.round(decoded.getHeight() * s)),
          true);
    }

    final Bitmap srcBmp = decoded;
    float d = getResources().getDisplayMetrics().density;
    float kbAspect = (_previewHost.getWidth() > 0 && _previewHost.getHeight() > 0)
        ? ((float)_previewHost.getWidth() / _previewHost.getHeight())
        : (10f / 4.2f);

    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    int pad = (int)(12 * d);
    root.setPadding(pad, pad, pad, pad);

    final CropImageView cropView = new CropImageView(this, srcBmp, kbAspect);
    cropView.setLayoutParams(new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, (int)(240 * d)));
    root.addView(cropView);

    TextView zoomLbl = new TextView(this);
    zoomLbl.setText(R.string.theme_bg_crop_zoom);
    zoomLbl.setPadding(0, (int)(10 * d), 0, (int)(4 * d));
    root.addView(zoomLbl);

    SeekBar zoomBar = new SeekBar(this);
    zoomBar.setMax(200);
    zoomBar.setProgress(0);
    zoomBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override
      public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser)
      {
        cropView.setZoom(1.0f + (progress / 100f));
      }
      @Override public void onStartTrackingTouch(SeekBar seekBar) {}
      @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    });
    root.addView(zoomBar);

    new AlertDialog.Builder(this)
      .setTitle(R.string.theme_bg_crop_title)
      .setView(root)
      .setPositiveButton(R.string.theme_picker_apply, new DialogInterface.OnClickListener() {
        @Override
        public void onClick(DialogInterface dialog, int which)
        {
          Bitmap cropped = cropView.renderCroppedBitmap(900);
          boolean hadImage = _workingTheme.backgroundImageBase64 != null
              && !_workingTheme.backgroundImageBase64.isEmpty();
          _workingTheme.backgroundImageBase64 = CustomTheme.encodeBitmapToBase64(cropped);
          if (!hadImage && _workingTheme.backgroundDim == 0)
            _workingTheme.backgroundDim = 25;
          buildVisualControls();
          renderPreview();
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  private static final class CropImageView extends View
  {
    private final Bitmap _bmp;
    private final float _aspect;
    private final Paint _bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint _scrimPaint = new Paint();
    private final Paint _borderPaint = new Paint();
    private final RectF _frame = new RectF();
    private final RectF _drawRect = new RectF();
    private float _zoom = 1.0f;
    private float _panX = 0f;
    private float _panY = 0f;
    private float _lastTouchX;
    private float _lastTouchY;

    CropImageView(Activity ctx, Bitmap bmp, float aspect)
    {
      super(ctx);
      _bmp = bmp;
      _aspect = aspect;
      _scrimPaint.setColor(0x99000000);
      _borderPaint.setColor(Color.WHITE);
      _borderPaint.setStyle(Paint.Style.STROKE);
      _borderPaint.setStrokeWidth(3f);
    }

    void setZoom(float z)
    {
      _zoom = Math.max(1.0f, Math.min(3.0f, z));
      clampPan();
      invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh)
    {
      super.onSizeChanged(w, h, oldw, oldh);
      float pad = 16f;
      float availW = w - pad * 2;
      float availH = h - pad * 2;
      float fw = availW;
      float fh = fw / _aspect;
      if (fh > availH)
      {
        fh = availH;
        fw = fh * _aspect;
      }
      float left = (w - fw) / 2f;
      float top = (h - fh) / 2f;
      _frame.set(left, top, left + fw, top + fh);
      clampPan();
    }

    private float baseScale()
    {
      if (_frame.width() <= 0 || _frame.height() <= 0)
        return 1f;
      return Math.max(_frame.width() / _bmp.getWidth(), _frame.height() / _bmp.getHeight());
    }

    private void clampPan()
    {
      float s = baseScale() * _zoom;
      float dw = _bmp.getWidth() * s;
      float dh = _bmp.getHeight() * s;
      float maxPanX = Math.max(0f, (dw - _frame.width()) / 2f);
      float maxPanY = Math.max(0f, (dh - _frame.height()) / 2f);
      _panX = Math.max(-maxPanX, Math.min(maxPanX, _panX));
      _panY = Math.max(-maxPanY, Math.min(maxPanY, _panY));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event)
    {
      switch (event.getActionMasked())
      {
        case MotionEvent.ACTION_DOWN:
          _lastTouchX = event.getX();
          _lastTouchY = event.getY();
          return true;
        case MotionEvent.ACTION_MOVE:
          _panX += event.getX() - _lastTouchX;
          _panY += event.getY() - _lastTouchY;
          _lastTouchX = event.getX();
          _lastTouchY = event.getY();
          clampPan();
          invalidate();
          return true;
      }
      return super.onTouchEvent(event);
    }

    @Override
    protected void onDraw(Canvas canvas)
    {
      canvas.drawColor(0xFF111827);
      float s = baseScale() * _zoom;
      float dw = _bmp.getWidth() * s;
      float dh = _bmp.getHeight() * s;
      float cx = _frame.centerX() + _panX;
      float cy = _frame.centerY() + _panY;
      _drawRect.set(cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f);
      canvas.drawBitmap(_bmp, null, _drawRect, _bmpPaint);

      // Dim outside crop frame
      canvas.drawRect(0, 0, getWidth(), _frame.top, _scrimPaint);
      canvas.drawRect(0, _frame.bottom, getWidth(), getHeight(), _scrimPaint);
      canvas.drawRect(0, _frame.top, _frame.left, _frame.bottom, _scrimPaint);
      canvas.drawRect(_frame.right, _frame.top, getWidth(), _frame.bottom, _scrimPaint);
      canvas.drawRect(_frame, _borderPaint);
    }

    Bitmap renderCroppedBitmap(int outWidth)
    {
      int outHeight = Math.max(1, Math.round(outWidth / _aspect));
      Bitmap out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888);
      Canvas c = new Canvas(out);
      float s = baseScale() * _zoom;
      float dw = _bmp.getWidth() * s;
      float dh = _bmp.getHeight() * s;
      float cx = _frame.centerX() + _panX;
      float cy = _frame.centerY() + _panY;
      float left = cx - dw / 2f;
      float top = cy - dh / 2f;
      float srcScale = outWidth / _frame.width();
      RectF dst = new RectF(
          (left - _frame.left) * srcScale,
          (top - _frame.top) * srcScale,
          (left - _frame.left + dw) * srcScale,
          (top - _frame.top + dh) * srcScale);
      c.drawBitmap(_bmp, null, dst, _bmpPaint);
      return out;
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
