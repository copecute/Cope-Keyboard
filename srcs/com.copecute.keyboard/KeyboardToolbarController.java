package com.copecute.keyboard;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.ContextThemeWrapper;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.copecute.keyboard.suggestions.CandidatesView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Manages the Gboard-style top toolbar strip, expandable 2-column Tools Menu
 * (with Gboard-style drag/tap Edit Mode), Text Editing pane, and Copecute
 * Voice Typing pane inside R.layout.keyboard.
 */
public final class KeyboardToolbarController
{
  public interface Host
  {
    InputConnection getInputConnection();
    void dispatchKey(KeyValue kv);
    void hideKeyboard();
    void closePreviewIfAny();
  }

  private enum Mode { KEYBOARD, TOOLS_MENU, TEXT_EDIT, VOICE, TRANSLATE }

  private static final String PREF_TOOLBAR_IDS = "toolbar_tool_ids";
  private static final String PREF_MENU_IDS = "menu_tool_ids";
  private static final String PREF_TRANSLATE_SRC = "translate_src_lang";
  private static final String PREF_TRANSLATE_DST = "translate_dst_lang";

  private static final List<String> DEFAULT_TOOLBAR_IDS = Arrays.asList(
      "translate", "text_edit", "clipboard", "search", "emoji", "undo", "redo", "settings");
  private static final List<String> DEFAULT_MENU_IDS = Arrays.asList(
      "theme", "globe", "voice", "numeric", "switch_ime", "hide_kb");

  private static final class ToolItem
  {
    final String id;
    final int iconRes;
    final int titleRes;
    final boolean hasChevron;
    final Runnable action;

    ToolItem(String id, int iconRes, int titleRes, boolean hasChevron, Runnable action)
    {
      this.id = id;
      this.iconRes = iconRes;
      this.titleRes = titleRes;
      this.hasChevron = hasChevron;
      this.action = action;
    }
  }

  private final Context _ctx;
  private final ViewGroup _container;
  private final CandidatesView _candidatesView;
  private final Keyboard2View _keyboardView;
  private final LinearLayout _toolsMenuPane;
  private final LinearLayout _textEditPane;
  private final LinearLayout _textEditContent;
  private final Keyboard2View _textEditBottomKeyboard;
  private final LinearLayout _voicePane;
  private final ImageButton _menuBtn;
  private final ImageButton _voiceBtn;
  private final View _toolbarGroup;
  private final LinearLayout _toolbarIcons;
  private final Host _host;
  private final RamblerVoiceInput _copecuteVoice;
  private final KeyboardTranslatorManager _translatorManager;
  private final Map<String, ToolItem> _toolRegistry = new LinkedHashMap<String, ToolItem>();
  private final List<String> _toolbarIds = new ArrayList<String>();
  private final List<String> _menuIds = new ArrayList<String>();

  private View _translateBar;
  private ImageButton _translateBackBtn;
  private TextView _translateSrcBtn;
  private TextView _translateSwapBtn;
  private TextView _translateDstBtn;
  private ImageButton _translateModelBtn;
  private EditText _translateInput;
  private ImageButton _translateCommitBtn;
  private ProgressBar _translateCommitProgress;
  private InputConnection _translateInputConnection;
  private String _translateSrcLang = KeyboardTranslatorManager.LANG_AUTO;
  private String _translateDstLang = "en";
  private String _lastTranslatedText = "";
  private final Handler _translateHandler = new Handler(Looper.getMainLooper());
  private Runnable _translateDebounceRunnable;

  private Config _config;
  private Mode _mode = Mode.KEYBOARD;
  private boolean _editMode = false;
  private boolean _selectMode = false;
  private int _selAnchor = -1;
  private int _selActive = -1;
  private int _colorKey = 0xFF3A3A3C;
  private int _colorKeyActivated = 0xFF4F4F52;
  private int _colorLabel = 0xFFFFFFFF;
  private int _colorLabelActivated = 0xFF4DA3FF;
  private float _cornerRadiusPx = 18f;

  private TextView _voiceStatusTv;
  private ImageButton _voiceMicBtn;
  private TextView _voiceBtPill;

  private final Handler _repeatHandler = new Handler(Looper.getMainLooper());
  private Runnable _repeatRunnable;

  public KeyboardToolbarController(Context ctx, ViewGroup container, Host host)
  {
    _ctx = ctx;
    _container = container;
    _host = host;
    _candidatesView = (CandidatesView)container.findViewById(R.id.candidates_view);
    _keyboardView = (Keyboard2View)container.findViewById(R.id.keyboard_view);
    _toolsMenuPane = (LinearLayout)container.findViewById(R.id.tools_menu_pane);
    _textEditPane = (LinearLayout)container.findViewById(R.id.text_edit_pane);
    _textEditContent = (LinearLayout)container.findViewById(R.id.text_edit_content);
    _textEditBottomKeyboard = (Keyboard2View)container.findViewById(R.id.text_edit_bottom_keyboard);
    _voicePane = (LinearLayout)container.findViewById(R.id.voice_pane);
    _menuBtn = (ImageButton)container.findViewById(R.id.toolbar_menu_btn);
    _voiceBtn = (ImageButton)container.findViewById(R.id.toolbar_voice_btn);
    _toolbarGroup = container.findViewById(R.id.candidates_toolbar_group);
    _toolbarIcons = (LinearLayout)container.findViewById(R.id.candidates_toolbar_icons);

    _copecuteVoice = new RamblerVoiceInput(ctx, new RamblerVoiceInput.Listener() {
      @Override
      public void onVoiceStateChanged(boolean listening, String statusText, float level01)
      {
        updateVoiceUi(listening, statusText, level01);
      }

      @Override
      public void onVoiceEnded()
      {
        if (_mode == Mode.VOICE)
          updateVoiceUi(false, _ctx.getString(R.string.voice_status_stopped), 0f);
      }
    });

    _translatorManager = new KeyboardTranslatorManager(ctx);
    initTranslateViews(container);

    initToolRegistry();
    loadToolOrder();

    if (_menuBtn != null)
    {
      _menuBtn.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          vibrateTap();
          if (_editMode)
          {
            _editMode = false;
            saveToolOrder();
            refreshToolbarAndMenu();
            return;
          }
          if (_mode == Mode.KEYBOARD && _candidatesView != null && _candidatesView.isShowingSuggestions())
          {
            _candidatesView.setForceToolbarStrip(true);
            return;
          }
          if (_mode == Mode.TOOLS_MENU)
            setMode(Mode.KEYBOARD);
          else
            setMode(Mode.TOOLS_MENU);
        }
      });
    }

    if (_voiceBtn != null)
    {
      _voiceBtn.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          vibrateTap();
          openVoiceTyping();
        }
      });
    }

    if (_keyboardView != null)
    {
      _keyboardView.setOnInsetsChangedListener(new Runnable() {
        @Override
        public void run()
        {
          applyPaneInsets();
        }
      });
    }

    if (_toolbarGroup != null)
    {
      _toolbarGroup.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
        @Override
        public void onLayoutChange(View v, int left, int top, int right, int bottom,
            int oldLeft, int oldTop, int oldRight, int oldBottom)
        {
          int w = right - left;
          if (w > 0 && w != (oldRight - oldLeft))
            updateToolbarIconWidths(w);
        }
      });
    }

    buildQuickToolbarIcons();
    applyTheme(null);
  }

  private void vibrateTap()
  {
    Config cfg = (_config != null) ? _config : Config.globalConfig();
    if (cfg != null)
      VibratorCompat.vibrate(_container, cfg, VibratorCompat.Mode.TAP);
  }

  private void initToolRegistry()
  {
    registerTool("emoji", R.drawable.ic_toolbar_emoji, R.string.toolbar_emoji, true, new Runnable() {
      @Override public void run() {
        setMode(Mode.KEYBOARD);
        _host.dispatchKey(KeyValue.getKeyByName("switch_emoji"));
      }
    });
    registerTool("text_edit", R.drawable.ic_toolbar_text_edit, R.string.toolbar_text_edit, true, new Runnable() {
      @Override public void run() { setMode(Mode.TEXT_EDIT); }
    });
    registerTool("translate", R.drawable.ic_toolbar_translate, R.string.toolbar_translate, true, new Runnable() {
      @Override public void run() {
        if (_mode == Mode.TRANSLATE)
          closeTranslateMode(false);
        else
          setMode(Mode.TRANSLATE);
      }
    });
    registerTool("clipboard", R.drawable.ic_settings_clipboard, R.string.toolbar_clipboard, true, new Runnable() {
      @Override public void run() {
        setMode(Mode.KEYBOARD);
        _host.dispatchKey(KeyValue.getKeyByName("switch_clipboard"));
      }
    });
    registerTool("search", R.drawable.ic_toolbar_search, R.string.toolbar_search, true, new Runnable() {
      @Override public void run() { openFloatingWebSearch(); }
    });
    registerTool("theme", R.drawable.ic_settings_theme, R.string.toolbar_theme, true, new Runnable() {
      @Override public void run() { launchActivity(ThemePickerActivity.class); }
    });
    registerTool("globe", R.drawable.ic_toolbar_globe, R.string.dictionary_switcher_title, false, new Runnable() {
      @Override public void run() {
        setMode(Mode.KEYBOARD);
        _host.dispatchKey(KeyValue.getKeyByName("change_dictionary"));
      }
    });
    registerTool("undo", R.drawable.ic_toolbar_undo, R.string.toolbar_undo, false, new Runnable() {
      @Override public void run() { _host.dispatchKey(KeyValue.getKeyByName("undo")); }
    });
    registerTool("redo", R.drawable.ic_toolbar_redo, R.string.toolbar_redo, false, new Runnable() {
      @Override public void run() { _host.dispatchKey(KeyValue.getKeyByName("redo")); }
    });
    registerTool("settings", R.drawable.cog_outline, R.string.toolbar_settings, true, new Runnable() {
      @Override public void run() { launchActivity(SettingsActivity.class); }
    });
    registerTool("voice", R.drawable.ic_toolbar_mic, R.string.toolbar_voice, false, new Runnable() {
      @Override public void run() {
        if (!openVoiceTyping())
        {
          setMode(Mode.KEYBOARD);
          _host.dispatchKey(KeyValue.getKeyByName("voice_typing"));
        }
      }
    });
    registerTool("numeric", R.drawable.ic_toolbar_numpad, R.string.toolbar_numeric, false, new Runnable() {
      @Override public void run() {
        setMode(Mode.KEYBOARD);
        _host.dispatchKey(KeyValue.getKeyByName("switch_numeric"));
      }
    });
    registerTool("switch_ime", R.drawable.ic_settings_languages, R.string.toolbar_switch_ime, false, new Runnable() {
      @Override public void run() { _host.dispatchKey(KeyValue.getKeyByName("change_method")); }
    });
    registerTool("hide_kb", R.drawable.ic_toolbar_hide_kb, R.string.toolbar_hide_kb, false, new Runnable() {
      @Override public void run() {
        setMode(Mode.KEYBOARD);
        _host.hideKeyboard();
      }
    });
  }

  private void registerTool(String id, int iconRes, int titleRes, boolean hasChevron, Runnable action)
  {
    _toolRegistry.put(id, new ToolItem(id, iconRes, titleRes, hasChevron, action));
  }

  private void loadToolOrder()
  {
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(_ctx);
    _toolbarIds.clear();
    _menuIds.clear();
    String tbRaw = prefs.getString(PREF_TOOLBAR_IDS, null);
    String menuRaw = prefs.getString(PREF_MENU_IDS, null);
    if (tbRaw != null && !tbRaw.isEmpty())
    {
      for (String id : tbRaw.split(","))
        if (_toolRegistry.containsKey(id) && !_toolbarIds.contains(id))
          _toolbarIds.add(id);
    }
    if (_toolbarIds.isEmpty())
      _toolbarIds.addAll(DEFAULT_TOOLBAR_IDS);

    if (menuRaw != null && !menuRaw.isEmpty())
    {
      for (String id : menuRaw.split(","))
        if (_toolRegistry.containsKey(id) && !_toolbarIds.contains(id) && !_menuIds.contains(id))
          _menuIds.add(id);
    }
    else
    {
      for (String id : DEFAULT_MENU_IDS)
        if (_toolRegistry.containsKey(id) && !_toolbarIds.contains(id) && !_menuIds.contains(id))
          _menuIds.add(id);
    }
    // Ensure every registered tool not in the toolbar is present in the menu
    for (String id : _toolRegistry.keySet())
    {
      if (!_toolbarIds.contains(id) && !_menuIds.contains(id))
        _menuIds.add(id);
    }
  }

  private void saveToolOrder()
  {
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(_ctx);
    prefs.edit()
        .putString(PREF_TOOLBAR_IDS, TextUtils.join(",", _toolbarIds))
        .putString(PREF_MENU_IDS, TextUtils.join(",", _menuIds))
        .apply();
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(_ctx, prefs);
  }

  private void applyPaneInsets()
  {
    if (_keyboardView == null)
      return;
    float d = _ctx.getResources().getDisplayMetrics().density;
    int mLeft = _keyboardView.getContentMarginLeft();
    int mRight = _keyboardView.getContentMarginRight();
    int mBottom = _keyboardView.getContentMarginBottom();
    if (_toolsMenuPane != null)
    {
      _toolsMenuPane.setClipToPadding(false);
      _toolsMenuPane.setPadding(mLeft, 0, mRight, mBottom);
    }
    if (_textEditContent != null)
    {
      int pad = (int)(8 * d);
      _textEditContent.setPadding(
          Math.max(pad, mLeft),
          (int)(4 * d),
          Math.max(pad, mRight),
          (int)(4 * d));
    }
    if (_voicePane != null)
    {
      int pad = (int)(12 * d);
      _voicePane.setPadding(
          Math.max(pad, mLeft),
          (int)(6 * d),
          Math.max(pad, mRight),
          pad + mBottom);
    }
  }

  public void applyTheme(Config config)
  {
    _config = config;
    if (_textEditBottomKeyboard != null && config != null)
      _textEditBottomKeyboard.setConfig(config);
    float d = _ctx.getResources().getDisplayMetrics().density;
    if (config != null && config.custom_theme != null)
    {
      CustomTheme ct = config.custom_theme;
      _colorKey = ct.colorKey;
      _colorKeyActivated = ct.colorKeyActivated;
      _colorLabel = ct.colorLabel;
      _colorLabelActivated = ct.colorLabelActivated;
      _cornerRadiusPx = Math.max(8f * d, ct.keyBorderRadiusDp * d);
    }
    else
    {
      Context themeCtx = (config != null && config.theme != 0)
          ? new ContextThemeWrapper(_ctx, config.theme) : _ctx;
      Theme th = new Theme(themeCtx, null, null);
      _colorKey = (th.colorKey != 0) ? th.colorKey : 0xFF3A3A3C;
      _colorKeyActivated = (th.colorKeyActivated != 0) ? th.colorKeyActivated : 0xFF555558;
      _colorLabel = (th.labelColor != 0) ? th.labelColor : 0xFFFFFFFF;
      _colorLabelActivated = (th.activatedColor != 0) ? th.activatedColor : 0xFF4DA3FF;
      _cornerRadiusPx = (th.keyBorderRadius > 0) ? th.keyBorderRadius : 8f * d;
    }

    refreshToolbarAndMenu();
  }

  private void refreshToolbarAndMenu()
  {
    float d = _ctx.getResources().getDisplayMetrics().density;
    if (_menuBtn != null)
    {
      _menuBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
      _menuBtn.setBackground(makeHighlightDrawable(Color.TRANSPARENT, _colorKeyActivated, 18f * d, 0, 0));
      if (_editMode)
        _menuBtn.setImageResource(R.drawable.ic_toolbar_check);
      else
        _menuBtn.setImageResource(_mode == Mode.TOOLS_MENU ? R.drawable.ic_close : R.drawable.ic_toolbar_menu);
    }
    if (_voiceBtn != null)
    {
      _voiceBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
      _voiceBtn.setBackground(makeHighlightDrawable(_colorKey, _colorKeyActivated, 18f * d, 0, 0));
    }
    if (_toolbarGroup != null)
    {
      if (_editMode && _mode == Mode.TOOLS_MENU)
      {
        GradientDrawable border = new GradientDrawable();
        border.setColor(Color.TRANSPARENT);
        border.setCornerRadius(20f * d);
        border.setStroke((int)(2 * d), _colorLabelActivated);
        _toolbarGroup.setBackground(border);
      }
      else
      {
        _toolbarGroup.setBackground(null);
      }
    }
    buildQuickToolbarIcons();
    if (_mode == Mode.TOOLS_MENU)
      buildToolsMenu();
    else if (_mode == Mode.TEXT_EDIT)
      buildTextEditPane();
    else if (_mode == Mode.VOICE)
      buildVoicePane();
    else if (_mode == Mode.TRANSLATE)
      styleTranslateBar();
  }

  public boolean isTranslateMode()
  {
    return _mode == Mode.TRANSLATE;
  }

  public InputConnection getActiveInputConnection()
  {
    if (_mode == Mode.TRANSLATE && _translateInput != null)
    {
      if (_translateInputConnection == null)
        _translateInputConnection = createTranslateInputConnection();
      return _translateInputConnection;
    }
    return _host.getInputConnection();
  }

  public boolean onTranslateActionKey()
  {
    if (_mode != Mode.TRANSLATE)
      return false;
    commitTranslation(true);
    return true;
  }

  public boolean openVoiceTyping()
  {
    if (!android.speech.SpeechRecognizer.isRecognitionAvailable(_ctx))
      return false;
    setMode(Mode.VOICE);
    _copecuteVoice.start(_host.getInputConnection());
    return true;
  }

  public void resetToKeyboard()
  {
    _editMode = false;
    setMode(Mode.KEYBOARD);
  }

  public void destroy()
  {
    _translateHandler.removeCallbacksAndMessages(null);
    _copecuteVoice.destroy();
    _translatorManager.closeAll();
  }

  private void setMode(Mode newMode)
  {
    stopRepeat();
    if (newMode != Mode.TOOLS_MENU)
      _editMode = false;
    if (_mode == Mode.VOICE && newMode != Mode.VOICE)
      _copecuteVoice.stop();
    if (_mode == Mode.TRANSLATE && newMode != Mode.TRANSLATE)
      clearTranslateState(false);
    _mode = newMode;
    if (newMode != Mode.TEXT_EDIT)
    {
      _selectMode = false;
      _selAnchor = -1;
      _selActive = -1;
    }

    if (_translateBar != null)
      _translateBar.setVisibility(newMode == Mode.TRANSLATE ? View.VISIBLE : View.GONE);

    if (_candidatesView != null)
    {
      _candidatesView.setVisibility(
          (newMode == Mode.TEXT_EDIT || newMode == Mode.VOICE) ? View.GONE : View.VISIBLE);
      _candidatesView.setForceToolbarStrip(newMode == Mode.TOOLS_MENU || newMode == Mode.TRANSLATE);
    }

    if (_keyboardView != null)
      _keyboardView.setVisibility(
          (newMode == Mode.KEYBOARD || newMode == Mode.TRANSLATE)
              ? View.VISIBLE
              : (newMode == Mode.TEXT_EDIT ? View.GONE : View.INVISIBLE));

    if (_toolsMenuPane != null)
      _toolsMenuPane.setVisibility(newMode == Mode.TOOLS_MENU ? View.VISIBLE : View.GONE);

    if (_textEditPane != null)
      _textEditPane.setVisibility(newMode == Mode.TEXT_EDIT ? View.VISIBLE : View.GONE);

    if (_voicePane != null)
      _voicePane.setVisibility(newMode == Mode.VOICE ? View.VISIBLE : View.GONE);

    if (newMode == Mode.TRANSLATE && _translateInput != null)
    {
      _translateInputConnection = createTranslateInputConnection();
      _translateInput.requestFocus();
      updateTranslateLanguageButtons();
    }

    refreshToolbarAndMenu();
    applyPaneInsets();
  }

  private Drawable makeHighlightDrawable(
      int normalColor, int pressedColor, float cornerRadius, int strokeWidth, int strokeColor)
  {
    GradientDrawable normal = new GradientDrawable();
    normal.setColor(normalColor);
    normal.setCornerRadius(cornerRadius);
    if (strokeWidth > 0)
      normal.setStroke(strokeWidth, strokeColor);

    GradientDrawable pressed = new GradientDrawable();
    pressed.setColor(pressedColor);
    pressed.setCornerRadius(cornerRadius);
    if (strokeWidth > 0)
      pressed.setStroke(strokeWidth, strokeColor);

    StateListDrawable states = new StateListDrawable();
    states.addState(new int[]{ android.R.attr.state_pressed }, pressed);
    states.addState(new int[]{ android.R.attr.state_hovered }, pressed);
    states.addState(new int[]{ android.R.attr.state_focused }, pressed);
    states.addState(new int[]{}, normal);
    return states;
  }

  private void buildQuickToolbarIcons()
  {
    if (_toolbarIcons == null)
      return;
    _toolbarIcons.removeAllViews();
    float d = _ctx.getResources().getDisplayMetrics().density;
    int height = (int)(36 * d);
    int pad = (int)(8 * d);

    for (int idx = 0; idx < _toolbarIds.size(); idx++)
    {
      final String toolId = _toolbarIds.get(idx);
      final ToolItem item = _toolRegistry.get(toolId);
      if (item == null)
        continue;
      ImageButton btn = new ImageButton(_ctx);
      btn.setImageResource(item.iconRes);
      boolean isTranslateActive = (_mode == Mode.TRANSLATE && "translate".equals(toolId));
      btn.setImageTintList(ColorStateList.valueOf(isTranslateActive ? _colorLabelActivated : _colorLabel));
      btn.setBackground(makeHighlightDrawable(
          isTranslateActive ? _colorKeyActivated : Color.TRANSPARENT,
          _colorKeyActivated, 18f * d,
          isTranslateActive ? 2 : 0, _colorLabelActivated));
      btn.setScaleType(ImageView.ScaleType.FIT_CENTER);
      btn.setPadding(pad, pad, pad, pad);
      btn.setLayoutParams(new LinearLayout.LayoutParams(height, height));

      if (_editMode && _mode == Mode.TOOLS_MENU)
      {
        btn.setOnClickListener(new View.OnClickListener() {
          @Override
          public void onClick(View v)
          {
            vibrateTap();
            // Move from toolbar down to menu (keep at least 1 icon in toolbar)
            if (_toolbarIds.size() > 1)
            {
              _toolbarIds.remove(toolId);
              if (!_menuIds.contains(toolId))
                _menuIds.add(0, toolId);
              saveToolOrder();
              refreshToolbarAndMenu();
            }
          }
        });
        attachDragSupport(btn, "TB:" + toolId);
      }
      else
      {
        btn.setOnClickListener(new View.OnClickListener() {
          @Override
          public void onClick(View v)
          {
            vibrateTap();
            item.action.run();
          }
        });
      }
      _toolbarIcons.addView(btn);
    }

    if (_toolbarGroup != null && _toolbarGroup.getWidth() > 0)
      updateToolbarIconWidths(_toolbarGroup.getWidth());
  }

  private void attachDragSupport(View v, final String dragTag)
  {
    v.setOnLongClickListener(new View.OnLongClickListener() {
      @Override
      public boolean onLongClick(View view)
      {
        vibrateTap();
        ClipData data = ClipData.newPlainText("tool", dragTag);
        view.startDrag(data, new View.DragShadowBuilder(view), dragTag, 0);
        return true;
      }
    });
    v.setOnDragListener(new View.OnDragListener() {
      @Override
      public boolean onDrag(View target, DragEvent event)
      {
        if (event.getAction() == DragEvent.ACTION_DROP)
        {
          Object local = event.getLocalState();
          if (local instanceof String)
            handleToolDrop((String)local, dragTag);
        }
        return true;
      }
    });
  }

  private void handleToolDrop(String srcTag, String dstTag)
  {
    if (srcTag.equals(dstTag))
      return;
    boolean srcTb = srcTag.startsWith("TB:");
    boolean dstTb = dstTag.startsWith("TB:");
    String srcId = srcTag.substring(3);
    String dstId = dstTag.substring(3);

    if (srcTb && dstTb)
    {
      int i = _toolbarIds.indexOf(srcId);
      int j = _toolbarIds.indexOf(dstId);
      if (i >= 0 && j >= 0)
      {
        _toolbarIds.remove(i);
        _toolbarIds.add(j, srcId);
      }
    }
    else if (!srcTb && !dstTb)
    {
      int i = _menuIds.indexOf(srcId);
      int j = _menuIds.indexOf(dstId);
      if (i >= 0 && j >= 0)
      {
        _menuIds.remove(i);
        _menuIds.add(j, srcId);
      }
    }
    else if (!srcTb && dstTb)
    {
      int j = _toolbarIds.indexOf(dstId);
      if (j >= 0)
      {
        _menuIds.remove(srcId);
        if (!_toolbarIds.contains(srcId))
          _toolbarIds.add(j, srcId);
      }
    }
    else if (srcTb && !dstTb)
    {
      if (_toolbarIds.size() > 1)
      {
        _toolbarIds.remove(srcId);
        int j = _menuIds.indexOf(dstId);
        if (j >= 0 && !_menuIds.contains(srcId))
          _menuIds.add(j, srcId);
      }
    }
    vibrateTap();
    saveToolOrder();
    refreshToolbarAndMenu();
  }

  private void updateToolbarIconWidths(int containerWidth)
  {
    if (_toolbarIcons == null || containerWidth <= 0)
      return;
    final int slotWidth = Math.max(1, containerWidth / 5);
    for (int i = 0; i < _toolbarIcons.getChildCount(); i++)
    {
      View child = _toolbarIcons.getChildAt(i);
      ViewGroup.LayoutParams lp = child.getLayoutParams();
      if (lp != null && lp.width != slotWidth)
      {
        lp.width = slotWidth;
        child.setLayoutParams(lp);
      }
    }
  }

  private void buildToolsMenu()
  {
    if (_toolsMenuPane == null)
      return;
    _toolsMenuPane.removeAllViews();
    float d = _ctx.getResources().getDisplayMetrics().density;
    int pad = (int)(12 * d);

    LinearLayout root = new LinearLayout(_ctx);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setLayoutParams(new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    root.setPadding(pad, (int)(6 * d), pad, (int)(8 * d));

    if (_editMode)
    {
      TextView hint = new TextView(_ctx);
      hint.setText(R.string.toolbar_edit_hint);
      hint.setTextColor(_colorLabel);
      hint.setTextSize(13f);
      hint.setTypeface(null, Typeface.BOLD);
      hint.setGravity(Gravity.CENTER);
      LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      hlp.bottomMargin = (int)(8 * d);
      root.addView(hint, hlp);
    }

    LinearLayout grid = new LinearLayout(_ctx);
    grid.setOrientation(LinearLayout.VERTICAL);
    if (_editMode)
    {
      int gPad = (int)(8 * d);
      grid.setPadding(gPad, gPad, gPad, gPad);
      GradientDrawable border = new GradientDrawable();
      border.setColor(Color.TRANSPARENT);
      border.setCornerRadius(16f * d);
      border.setStroke((int)(2 * d), _colorLabelActivated);
      grid.setBackground(border);
    }

    int gap = (int)(8 * d);
    List<ToolItem> activeItems = new ArrayList<ToolItem>();
    for (String id : _menuIds)
    {
      if (_toolbarIds.contains(id))
        continue;
      ToolItem ti = _toolRegistry.get(id);
      if (ti != null)
        activeItems.add(ti);
    }

    if (activeItems.isEmpty() && _editMode)
    {
      TextView emptyDrop = new TextView(_ctx);
      emptyDrop.setText(R.string.toolbar_menu_empty_drop);
      emptyDrop.setTextColor(withAlpha(_colorLabel, 180));
      emptyDrop.setTextSize(13f);
      emptyDrop.setGravity(Gravity.CENTER);
      int ep = (int)(16 * d);
      emptyDrop.setPadding(ep, ep, ep, ep);
      emptyDrop.setOnDragListener(new View.OnDragListener() {
        @Override
        public boolean onDrag(View v, DragEvent event)
        {
          if (event.getAction() == DragEvent.ACTION_DROP)
          {
            Object local = event.getLocalState();
            if (local instanceof String)
            {
              String srcTag = (String)local;
              if (srcTag.startsWith("TB:") && _toolbarIds.size() > 1)
              {
                String srcId = srcTag.substring(3);
                _toolbarIds.remove(srcId);
                if (!_menuIds.contains(srcId))
                  _menuIds.add(srcId);
                vibrateTap();
                saveToolOrder();
                refreshToolbarAndMenu();
              }
            }
          }
          return true;
        }
      });
      grid.addView(emptyDrop);
    }

    for (int i = 0; i < activeItems.size(); i += 2)
    {
      LinearLayout row = new LinearLayout(_ctx);
      row.setOrientation(LinearLayout.HORIZONTAL);
      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      rlp.bottomMargin = gap;
      row.setLayoutParams(rlp);

      row.addView(makeToolPill(activeItems.get(i), d, false));
      if (i + 1 < activeItems.size())
      {
        row.addView(makeToolPill(activeItems.get(i + 1), d, true));
      }
      else
      {
        View spacer = new View(_ctx);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.setMarginStart(gap);
        spacer.setLayoutParams(slp);
        row.addView(spacer);
      }
      grid.addView(row);
    }
    ScrollView gridScroll = new ScrollView(_ctx);
    gridScroll.setFillViewport(false);
    gridScroll.addView(grid);
    root.addView(gridScroll, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

    if (!_editMode)
    {
      LinearLayout footer = new LinearLayout(_ctx);
      footer.setOrientation(LinearLayout.HORIZONTAL);
      footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
      LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      flp.topMargin = (int)(4 * d);
      footer.setLayoutParams(flp);

      ImageButton editBtn = new ImageButton(_ctx);
      editBtn.setImageResource(R.drawable.ic_toolbar_edit);
      editBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
      editBtn.setBackground(makeHighlightDrawable(
          Color.TRANSPARENT, _colorKeyActivated, 18f * d, (int)Math.max(1, d), withAlpha(_colorLabel, 90)));
      editBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
      int ePad = (int)(8 * d);
      editBtn.setPadding(ePad, ePad, ePad, ePad);
      editBtn.setLayoutParams(new LinearLayout.LayoutParams((int)(52 * d), (int)(34 * d)));
      editBtn.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          vibrateTap();
          _editMode = true;
          refreshToolbarAndMenu();
        }
      });
      footer.addView(editBtn);
      root.addView(footer);
    }

    _toolsMenuPane.addView(root);
  }

  private View makeToolPill(final ToolItem item, float d, boolean marginStart)
  {
    LinearLayout pill = new LinearLayout(_ctx);
    pill.setOrientation(LinearLayout.HORIZONTAL);
    pill.setGravity(Gravity.CENTER_VERTICAL);
    int hPad = (int)(14 * d);
    int vPad = (int)(12 * d);
    pill.setPadding(hPad, vPad, hPad, vPad);

    boolean inToolbar = _editMode && _toolbarIds.contains(item.id);
    pill.setBackground(makeHighlightDrawable(
        _colorKey, _colorKeyActivated, 24f * d,
        inToolbar ? (int)Math.max(2, 1.5f * d) : 0,
        inToolbar ? _colorLabelActivated : 0));

    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    if (marginStart)
      lp.setMarginStart((int)(8 * d));
    pill.setLayoutParams(lp);

    ImageView iv = new ImageView(_ctx);
    iv.setImageResource(item.iconRes);
    iv.setImageTintList(ColorStateList.valueOf(_colorLabel));
    int iconSize = (int)(20 * d);
    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSize, iconSize);
    ilp.setMarginEnd((int)(10 * d));
    pill.addView(iv, ilp);

    TextView tv = new TextView(_ctx);
    tv.setText(item.titleRes);
    tv.setTextColor(_colorLabel);
    tv.setTextSize(13f);
    tv.setMaxLines(1);
    tv.setEllipsize(TextUtils.TruncateAt.END);
    tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    pill.addView(tv);

    if (_editMode)
    {
      TextView badge = new TextView(_ctx);
      badge.setText(inToolbar ? "−" : "+");
      badge.setTextColor(inToolbar ? _colorLabelActivated : withAlpha(_colorLabel, 180));
      badge.setTextSize(16f);
      badge.setTypeface(null, Typeface.BOLD);
      pill.addView(badge);

      pill.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          vibrateTap();
          _menuIds.remove(item.id);
          if (!_toolbarIds.contains(item.id))
            _toolbarIds.add(0, item.id);
          saveToolOrder();
          refreshToolbarAndMenu();
        }
      });
      attachDragSupport(pill, "MN:" + item.id);
    }
    else
    {
      if (item.hasChevron)
      {
        ImageView chev = new ImageView(_ctx);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setImageTintList(ColorStateList.valueOf(withAlpha(_colorLabel, 160)));
        int cSize = (int)(16 * d);
        pill.addView(chev, new LinearLayout.LayoutParams(cSize, cSize));
      }
      pill.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          vibrateTap();
          item.action.run();
        }
      });
    }
    return pill;
  }

  private void buildTextEditPane()
  {
    LinearLayout target = (_textEditContent != null) ? _textEditContent : _textEditPane;
    if (target == null)
      return;
    target.removeAllViews();
    float d = _ctx.getResources().getDisplayMetrics().density;
    int gap = (int)(6 * d);
    applyPaneInsets();

    LinearLayout header = new LinearLayout(_ctx);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    hlp.bottomMargin = (int)(6 * d);
    header.setLayoutParams(hlp);

    ImageButton backBtn = new ImageButton(_ctx);
    backBtn.setImageResource(R.drawable.ic_arrow_back);
    backBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
    backBtn.setBackground(makeHighlightDrawable(_colorKey, _colorKeyActivated, 17f * d, 0, 0));
    int bSize = (int)(34 * d);
    backBtn.setPadding((int)(7 * d), (int)(7 * d), (int)(7 * d), (int)(7 * d));
    backBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
    backBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { vibrateTap(); setMode(Mode.KEYBOARD); }
    });
    header.addView(backBtn, new LinearLayout.LayoutParams(bSize, bSize));

    TextView title = new TextView(_ctx);
    title.setText(R.string.toolbar_text_edit);
    title.setTextColor(_colorLabel);
    title.setTextSize(16f);
    title.setTypeface(null, Typeface.BOLD);
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    tlp.setMarginStart((int)(10 * d));
    header.addView(title, tlp);
    target.addView(header);

    LinearLayout topGrid = new LinearLayout(_ctx);
    topGrid.setOrientation(LinearLayout.HORIZONTAL);
    topGrid.setLayoutParams(new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 3f));

    topGrid.addView(makeEditKey("‹", 20f, false, false, new Runnable() {
      @Override public void run() { moveCursorHorizontal(-1); }
    }, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)));

    LinearLayout col2 = new LinearLayout(_ctx);
    col2.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams c2lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    c2lp.setMarginStart(gap);
    col2.setLayoutParams(c2lp);
    col2.addView(makeEditKey("⌃", 18f, false, false, new Runnable() {
      @Override public void run() { moveCursorVertical(-1); }
    }, weightLp(0, 0)));
    final TextView selectBtn = makeEditKey(
        _ctx.getString(R.string.text_edit_select), 14f, _selectMode, true, null, weightLp(gap, 0));
    selectBtn.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        _selectMode = !_selectMode;
        if (_selectMode)
          initSelectionAnchor();
        else
        {
          _selAnchor = -1;
          _selActive = -1;
          clearSelection();
        }
        styleEditKey(selectBtn, _selectMode);
      }
    });
    col2.addView(selectBtn);
    col2.addView(makeEditKey("⌄", 18f, false, false, new Runnable() {
      @Override public void run() { moveCursorVertical(1); }
    }, weightLp(gap, 0)));
    topGrid.addView(col2);

    LinearLayout.LayoutParams c3lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    c3lp.setMarginStart(gap);
    topGrid.addView(makeEditKey("›", 20f, false, false, new Runnable() {
      @Override public void run() { moveCursorHorizontal(1); }
    }, c3lp));

    LinearLayout col4 = new LinearLayout(_ctx);
    col4.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams c4lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    c4lp.setMarginStart(gap);
    col4.setLayoutParams(c4lp);
    col4.addView(makeEditKey(_ctx.getString(R.string.text_edit_select_all), 13f, false, true, new Runnable() {
      @Override public void run() { _host.dispatchKey(KeyValue.getKeyByName("selectAll")); }
    }, weightLp(0, 0)));
    col4.addView(makeEditKey(_ctx.getString(R.string.text_edit_copy), 13f, false, true, new Runnable() {
      @Override public void run() { _host.dispatchKey(KeyValue.getKeyByName("copy")); }
    }, weightLp(gap, 0)));
    col4.addView(makeEditKey(_ctx.getString(R.string.text_edit_paste), 13f, false, true, new Runnable() {
      @Override public void run() { _host.dispatchKey(KeyValue.getKeyByName("paste")); }
    }, weightLp(gap, 0)));
    topGrid.addView(col4);

    target.addView(topGrid);

    LinearLayout bottomRow = new LinearLayout(_ctx);
    bottomRow.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    brLp.topMargin = gap;
    bottomRow.setLayoutParams(brLp);

    bottomRow.addView(makeEditKey("|‹", 15f, false, true, new Runnable() {
      @Override public void run() { moveCursorLineEdge(true); }
    }, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)));

    LinearLayout.LayoutParams endLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    endLp.setMarginStart(gap);
    bottomRow.addView(makeEditKey("›|", 15f, false, true, new Runnable() {
      @Override public void run() { moveCursorLineEdge(false); }
    }, endLp));

    LinearLayout.LayoutParams cutLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    cutLp.setMarginStart(gap);
    bottomRow.addView(makeEditKey(_ctx.getString(R.string.text_edit_cut), 13f, false, true, new Runnable() {
      @Override public void run() { _host.dispatchKey(KeyValue.getKeyByName("cut")); }
    }, cutLp));

    LinearLayout.LayoutParams undoLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    undoLp.setMarginStart(gap);
    bottomRow.addView(makeEditKey(_ctx.getString(R.string.toolbar_undo), 13f, false, true, new Runnable() {
      @Override public void run() { _host.dispatchKey(KeyValue.getKeyByName("undo")); }
    }, undoLp));

    target.addView(bottomRow);
  }

  private LinearLayout.LayoutParams weightLp(int topMargin, int startMargin)
  {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    lp.topMargin = topMargin;
    lp.setMarginStart(startMargin);
    return lp;
  }

  private TextView makeEditKey(
      String label, float textSizeSp, boolean active, boolean singleClick,
      final Runnable action, LinearLayout.LayoutParams lp)
  {
    TextView tv = new TextView(_ctx);
    tv.setText(label);
    tv.setTextSize(textSizeSp);
    tv.setGravity(Gravity.CENTER);
    tv.setTypeface(null, Typeface.BOLD);
    tv.setLayoutParams(lp);
    styleEditKey(tv, active);

    if (action != null)
    {
      if (singleClick)
      {
        tv.setOnClickListener(new View.OnClickListener() {
          @Override public void onClick(View v) { vibrateTap(); action.run(); }
        });
      }
      else
      {
        tv.setOnTouchListener(new View.OnTouchListener() {
          @Override
          public boolean onTouch(View v, MotionEvent event)
          {
            switch (event.getActionMasked())
            {
              case MotionEvent.ACTION_DOWN:
                v.setPressed(true);
                vibrateTap();
                action.run();
                startRepeat(action);
                return true;
              case MotionEvent.ACTION_UP:
              case MotionEvent.ACTION_CANCEL:
                v.setPressed(false);
                stopRepeat();
                return true;
            }
            return false;
          }
        });
      }
    }
    return tv;
  }

  private void styleEditKey(TextView tv, boolean active)
  {
    int strokeW = active ? Math.max(2, (int)(2 * _ctx.getResources().getDisplayMetrics().density)) : 0;
    tv.setBackground(makeHighlightDrawable(
        active ? _colorKeyActivated : _colorKey,
        _colorKeyActivated,
        _cornerRadiusPx,
        strokeW,
        _colorLabelActivated));
    tv.setTextColor(active ? _colorLabelActivated : _colorLabel);
  }

  private void startRepeat(final Runnable action)
  {
    stopRepeat();
    _repeatRunnable = new Runnable() {
      @Override
      public void run()
      {
        action.run();
        _repeatHandler.postDelayed(this, 65);
      }
    };
    _repeatHandler.postDelayed(_repeatRunnable, 350);
  }

  private void stopRepeat()
  {
    if (_repeatRunnable != null)
    {
      _repeatHandler.removeCallbacks(_repeatRunnable);
      _repeatRunnable = null;
    }
  }

  private void initSelectionAnchor()
  {
    InputConnection conn = _host.getInputConnection();
    if (conn == null)
      return;
    ExtractedText et = conn.getExtractedText(new ExtractedTextRequest(), 0);
    if (et != null)
    {
      _selAnchor = et.selectionStart;
      _selActive = et.selectionEnd;
    }
  }

  private void clearSelection()
  {
    InputConnection conn = _host.getInputConnection();
    if (conn == null)
      return;
    ExtractedText et = conn.getExtractedText(new ExtractedTextRequest(), 0);
    if (et != null)
      conn.setSelection(et.selectionEnd, et.selectionEnd);
  }

  private void moveCursorHorizontal(int delta)
  {
    InputConnection conn = _host.getInputConnection();
    if (conn == null)
      return;
    ExtractedText et = conn.getExtractedText(new ExtractedTextRequest(), 0);
    if (et != null && et.text != null)
    {
      int len = et.text.length();
      if (_selectMode)
      {
        if (_selAnchor < 0)
          _selAnchor = et.selectionStart;
        int cur = (_selActive >= 0) ? _selActive : et.selectionEnd;
        _selActive = Math.max(0, Math.min(len, cur + delta));
        if (conn.setSelection(_selAnchor, _selActive))
          return;
      }
      else
      {
        int cur = (et.selectionStart != et.selectionEnd)
            ? (delta < 0 ? Math.min(et.selectionStart, et.selectionEnd) : Math.max(et.selectionStart, et.selectionEnd))
            : Math.max(0, Math.min(len, et.selectionEnd + delta));
        if (conn.setSelection(cur, cur))
          return;
      }
    }
    sendNavKey(delta < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
  }

  private void moveCursorVertical(int dir)
  {
    InputConnection conn = _host.getInputConnection();
    if (conn == null)
      return;
    ExtractedText et = conn.getExtractedText(new ExtractedTextRequest(), 0);
    if (et != null && et.text != null)
    {
      CharSequence text = et.text;
      int len = text.length();
      if (_selectMode && _selAnchor < 0)
        _selAnchor = et.selectionStart;
      int cur = _selectMode && _selActive >= 0 ? _selActive : et.selectionEnd;
      cur = Math.max(0, Math.min(len, cur));

      int lineStart = cur;
      while (lineStart > 0 && text.charAt(lineStart - 1) != '\n')
        lineStart--;
      int col = cur - lineStart;

      int target;
      if (dir < 0)
      {
        if (lineStart == 0)
          target = 0;
        else
        {
          int prevEnd = lineStart - 1;
          int prevStart = prevEnd;
          while (prevStart > 0 && text.charAt(prevStart - 1) != '\n')
            prevStart--;
          target = Math.min(prevStart + col, prevEnd);
        }
      }
      else
      {
        int lineEnd = cur;
        while (lineEnd < len && text.charAt(lineEnd) != '\n')
          lineEnd++;
        if (lineEnd >= len)
          target = len;
        else
        {
          int nextStart = lineEnd + 1;
          int nextEnd = nextStart;
          while (nextEnd < len && text.charAt(nextEnd) != '\n')
            nextEnd++;
          target = Math.min(nextStart + col, nextEnd);
        }
      }

      if (_selectMode)
      {
        _selActive = target;
        if (conn.setSelection(_selAnchor, _selActive))
          return;
      }
      else if (conn.setSelection(target, target))
      {
        return;
      }
    }
    sendNavKey(dir < 0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN);
  }

  private void moveCursorLineEdge(boolean toStart)
  {
    InputConnection conn = _host.getInputConnection();
    if (conn == null)
      return;
    ExtractedText et = conn.getExtractedText(new ExtractedTextRequest(), 0);
    if (et != null && et.text != null)
    {
      CharSequence text = et.text;
      int len = text.length();
      if (_selectMode && _selAnchor < 0)
        _selAnchor = et.selectionStart;
      int cur = _selectMode && _selActive >= 0 ? _selActive : et.selectionEnd;
      cur = Math.max(0, Math.min(len, cur));
      int target = cur;
      if (toStart)
      {
        while (target > 0 && text.charAt(target - 1) != '\n')
          target--;
      }
      else
      {
        while (target < len && text.charAt(target) != '\n')
          target++;
      }
      if (_selectMode)
      {
        _selActive = target;
        if (conn.setSelection(_selAnchor, _selActive))
          return;
      }
      else if (conn.setSelection(target, target))
      {
        return;
      }
    }
    sendNavKey(toStart ? KeyEvent.KEYCODE_MOVE_HOME : KeyEvent.KEYCODE_MOVE_END);
  }

  private void sendNavKey(int keyCode)
  {
    InputConnection conn = _host.getInputConnection();
    if (conn != null)
    {
      if (_selectMode)
      {
        long now = android.os.SystemClock.uptimeMillis();
        conn.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0));
        conn.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0,
            KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON));
        conn.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0,
            KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON));
        conn.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0));
      }
      else
      {
        conn.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        conn.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
      }
    }
  }

  private void sendRawKey(int keyCode)
  {
    InputConnection conn = _host.getInputConnection();
    if (conn != null)
    {
      conn.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
      conn.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
    }
  }

  private void buildVoicePane()
  {
    if (_voicePane == null)
      return;
    _voicePane.removeAllViews();
    float d = _ctx.getResources().getDisplayMetrics().density;

    LinearLayout header = new LinearLayout(_ctx);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setLayoutParams(new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    ImageButton backBtn = new ImageButton(_ctx);
    backBtn.setImageResource(R.drawable.ic_arrow_back);
    backBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
    backBtn.setBackground(makeHighlightDrawable(_colorKey, _colorKeyActivated, 17f * d, 0, 0));
    int bSize = (int)(34 * d);
    backBtn.setPadding((int)(7 * d), (int)(7 * d), (int)(7 * d), (int)(7 * d));
    backBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
    backBtn.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { vibrateTap(); setMode(Mode.KEYBOARD); }
    });
    header.addView(backBtn, new LinearLayout.LayoutParams(bSize, bSize));

    TextView title = new TextView(_ctx);
    title.setText(R.string.pref_screen_voice_title);
    title.setTextColor(_colorLabel);
    title.setTextSize(15f);
    title.setTypeface(null, Typeface.BOLD);
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    tlp.setMarginStart((int)(10 * d));
    header.addView(title, tlp);

    ImageButton settingsBtn = new ImageButton(_ctx);
    settingsBtn.setImageResource(R.drawable.cog_outline);
    settingsBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
    settingsBtn.setBackground(makeHighlightDrawable(Color.TRANSPARENT, _colorKeyActivated, 17f * d, 0, 0));
    settingsBtn.setPadding((int)(6 * d), (int)(6 * d), (int)(6 * d), (int)(6 * d));
    settingsBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
    settingsBtn.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        _host.closePreviewIfAny();
        Intent i = new Intent(_ctx, SettingsActivity.class);
        i.putExtra(SettingsActivity.EXTRA_XML_RES, R.xml.settings_voice_typing);
        i.putExtra(SettingsActivity.EXTRA_TITLE_RES, R.string.pref_screen_voice_title);
        i.putExtra(SettingsActivity.EXTRA_LIVE_PREVIEW, false);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        _ctx.startActivity(i);
      }
    });
    header.addView(settingsBtn, new LinearLayout.LayoutParams(bSize, bSize));
    _voicePane.addView(header);

    LinearLayout center = new LinearLayout(_ctx);
    center.setOrientation(LinearLayout.VERTICAL);
    center.setGravity(Gravity.CENTER);
    center.setLayoutParams(new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

    _voiceMicBtn = new ImageButton(_ctx);
    _voiceMicBtn.setImageResource(R.drawable.ic_toolbar_mic);
    _voiceMicBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
    int micSize = (int)(72 * d);
    int micPad = (int)(18 * d);
    _voiceMicBtn.setPadding(micPad, micPad, micPad, micPad);
    _voiceMicBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
    _voiceMicBtn.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        if (_copecuteVoice.isListening())
          _copecuteVoice.stop();
        else
          _copecuteVoice.start(_host.getInputConnection());
      }
    });
    center.addView(_voiceMicBtn, new LinearLayout.LayoutParams(micSize, micSize));

    _voiceStatusTv = new TextView(_ctx);
    _voiceStatusTv.setText(R.string.voice_status_initializing);
    _voiceStatusTv.setTextColor(_colorLabel);
    _voiceStatusTv.setTextSize(14f);
    _voiceStatusTv.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    stLp.topMargin = (int)(10 * d);
    center.addView(_voiceStatusTv, stLp);
    _voicePane.addView(center);

    LinearLayout bottom = new LinearLayout(_ctx);
    bottom.setOrientation(LinearLayout.HORIZONTAL);
    bottom.setGravity(Gravity.CENTER_VERTICAL);

    _voiceBtPill = new TextView(_ctx);
    _voiceBtPill.setTextSize(12f);
    _voiceBtPill.setTypeface(null, Typeface.BOLD);
    _voiceBtPill.setPadding((int)(14 * d), (int)(8 * d), (int)(14 * d), (int)(8 * d));
    updateBtPillStyle();
    _voiceBtPill.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        boolean next = !RamblerVoiceInput.isBluetoothMicEnabled(_ctx);
        RamblerVoiceInput.setBluetoothMicEnabled(_ctx, next);
        updateBtPillStyle();
        if (_copecuteVoice.isListening())
          _copecuteVoice.start(_host.getInputConnection());
      }
    });
    bottom.addView(_voiceBtPill);

    View spacer = new View(_ctx);
    spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
    bottom.addView(spacer);

    TextView delBtn = makeEditKey("⌫", 16f, false, false, new Runnable() {
      @Override public void run() { sendRawKey(KeyEvent.KEYCODE_DEL); }
    }, new LinearLayout.LayoutParams((int)(56 * d), (int)(40 * d)));
    bottom.addView(delBtn);

    _voicePane.addView(bottom);
    updateVoiceUi(_copecuteVoice.isListening(),
        _copecuteVoice.isListening()
            ? _ctx.getString(R.string.voice_status_listening)
            : _ctx.getString(R.string.voice_status_stopped),
        0f);
  }

  private void updateBtPillStyle()
  {
    if (_voiceBtPill == null)
      return;
    boolean on = RamblerVoiceInput.isBluetoothMicEnabled(_ctx);
    _voiceBtPill.setText(on ? R.string.voice_bt_mic_on : R.string.voice_bt_mic_off);
    _voiceBtPill.setBackground(makeHighlightDrawable(
        on ? _colorKeyActivated : _colorKey,
        _colorKeyActivated,
        20f * _ctx.getResources().getDisplayMetrics().density,
        on ? 2 : 0,
        _colorLabelActivated));
    _voiceBtPill.setTextColor(on ? _colorLabelActivated : _colorLabel);
  }

  private void updateVoiceUi(boolean listening, String status, float level01)
  {
    if (_voiceStatusTv != null && status != null)
      _voiceStatusTv.setText(status);
    if (_voiceMicBtn != null)
    {
      GradientDrawable bg = new GradientDrawable();
      bg.setShape(GradientDrawable.OVAL);
      bg.setColor(listening ? _colorLabelActivated : _colorKey);
      _voiceMicBtn.setBackground(bg);
      float scale = listening ? (1.0f + level01 * 0.18f) : 1.0f;
      _voiceMicBtn.setScaleX(scale);
      _voiceMicBtn.setScaleY(scale);
    }
  }

  private void initTranslateViews(ViewGroup container)
  {
    _translateBar = container.findViewById(R.id.translate_bar_container);
    _translateBackBtn = (ImageButton)container.findViewById(R.id.translate_back_btn);
    _translateSrcBtn = (TextView)container.findViewById(R.id.translate_src_btn);
    _translateSwapBtn = (TextView)container.findViewById(R.id.translate_swap_btn);
    _translateDstBtn = (TextView)container.findViewById(R.id.translate_dst_btn);
    _translateModelBtn = (ImageButton)container.findViewById(R.id.translate_model_btn);
    _translateInput = (EditText)container.findViewById(R.id.translate_input);
    _translateCommitBtn = (ImageButton)container.findViewById(R.id.translate_commit_btn);
    _translateCommitProgress = (ProgressBar)container.findViewById(R.id.translate_commit_progress);

    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(_ctx);
    _translateSrcLang = prefs.getString(PREF_TRANSLATE_SRC, KeyboardTranslatorManager.LANG_AUTO);
    _translateDstLang = prefs.getString(PREF_TRANSLATE_DST, "en");

    if (_translateBackBtn != null)
    {
      _translateBackBtn.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { vibrateTap(); closeTranslateMode(false); }
      });
    }
    if (_translateSrcBtn != null)
    {
      _translateSrcBtn.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { vibrateTap(); showLanguagePicker(true); }
      });
    }
    if (_translateDstBtn != null)
    {
      _translateDstBtn.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { vibrateTap(); showLanguagePicker(false); }
      });
    }
    if (_translateSwapBtn != null)
    {
      _translateSwapBtn.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          vibrateTap();
          if (KeyboardTranslatorManager.LANG_AUTO.equals(_translateSrcLang))
          {
            String fallback = resolveFallbackSourceLang();
            _translateSrcLang = _translateDstLang;
            _translateDstLang = fallback.equals(_translateSrcLang) ? "vi" : fallback;
          }
          else
          {
            String tmp = _translateSrcLang;
            _translateSrcLang = _translateDstLang;
            _translateDstLang = tmp;
          }
          saveTranslateLangs();
          updateTranslateLanguageButtons();
          scheduleTranslation();
        }
      });
    }
    if (_translateModelBtn != null)
    {
      _translateModelBtn.setOnClickListener(new View.OnClickListener() {
        @Override
        public void onClick(View v)
        {
          vibrateTap();
          final String target = _translateDstLang;
          _translatorManager.deleteModel(target, new Runnable() {
            @Override
            public void run()
            {
              Toast.makeText(_ctx, R.string.translate_model_deleted, Toast.LENGTH_SHORT).show();
              updateTranslateLanguageButtons();
            }
          });
        }
      });
    }
    if (_translateCommitBtn != null)
    {
      _translateCommitBtn.setOnClickListener(new View.OnClickListener() {
        @Override public void onClick(View v) { vibrateTap(); commitTranslation(true); }
      });
    }
    if (_translateInput != null)
    {
      _translateInput.setShowSoftInputOnFocus(false);
      _translateInput.addTextChangedListener(new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        @Override
        public void afterTextChanged(Editable s)
        {
          if (_mode == Mode.TRANSLATE)
            scheduleTranslation();
        }
      });
    }
  }

  private void styleTranslateBar()
  {
    if (_translateBar == null)
      return;
    float d = _ctx.getResources().getDisplayMetrics().density;
    if (_translateBackBtn != null)
    {
      _translateBackBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
      _translateBackBtn.setBackground(makeHighlightDrawable(_colorKey, _colorKeyActivated, 17f * d, 0, 0));
    }
    if (_translateSrcBtn != null)
    {
      _translateSrcBtn.setTextColor(_colorLabel);
      _translateSrcBtn.setBackground(makeHighlightDrawable(_colorKey, _colorKeyActivated, 18f * d, 0, 0));
    }
    if (_translateDstBtn != null)
    {
      _translateDstBtn.setTextColor(_colorLabel);
      _translateDstBtn.setBackground(makeHighlightDrawable(_colorKey, _colorKeyActivated, 18f * d, 0, 0));
    }
    if (_translateSwapBtn != null)
      _translateSwapBtn.setTextColor(_colorLabel);
    if (_translateModelBtn != null)
      _translateModelBtn.setImageTintList(ColorStateList.valueOf(withAlpha(_colorLabel, 180)));
    if (_translateInput != null)
    {
      _translateInput.setTextColor(_colorLabel);
      _translateInput.setHintTextColor(withAlpha(_colorLabel, 140));
      GradientDrawable box = new GradientDrawable();
      box.setColor(withAlpha(_colorKey, 200));
      box.setCornerRadius(22f * d);
      box.setStroke(Math.max(2, (int)(1.5f * d)), _colorLabelActivated);
      _translateInput.setBackground(box);
    }
    if (_translateCommitBtn != null)
    {
      _translateCommitBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
      _translateCommitBtn.setBackground(makeHighlightDrawable(
          _colorLabelActivated, _colorKeyActivated, 18f * d, 0, 0));
    }
    if (_translateCommitProgress != null)
      _translateCommitProgress.setIndeterminateTintList(ColorStateList.valueOf(_colorLabel));
  }

  private InputConnection createTranslateInputConnection()
  {
    if (_translateInput == null)
      return null;
    final InputConnection raw = _translateInput.onCreateInputConnection(new EditorInfo());
    if (raw == null)
      return null;
    return new InputConnectionWrapper(raw, false) {
      @Override
      public boolean sendKeyEvent(KeyEvent event)
      {
        if (event != null && _translateInput != null)
        {
          if (_translateInput.dispatchKeyEvent(event))
            return true;
          if (event.getKeyCode() == KeyEvent.KEYCODE_DEL
              && event.getAction() == KeyEvent.ACTION_DOWN)
          {
            int selStart = _translateInput.getSelectionStart();
            int selEnd = _translateInput.getSelectionEnd();
            if (selStart != selEnd)
              return commitText("", 1);
            return deleteSurroundingText(1, 0);
          }
        }
        return super.sendKeyEvent(event);
      }
    };
  }

  private void updateTranslateLanguageButtons()
  {
    if (_translateSrcBtn != null)
      _translateSrcBtn.setText(KeyboardTranslatorManager.getDisplayName(_ctx, _translateSrcLang));
    if (_translateDstBtn != null)
      _translateDstBtn.setText(KeyboardTranslatorManager.getDisplayName(_ctx, _translateDstLang));
    if (_translateModelBtn != null)
    {
      _translatorManager.isModelDownloaded(_translateDstLang, new KeyboardTranslatorManager.ModelStatusCallback() {
        @Override
        public void onResult(final boolean downloaded)
        {
          if (_translateModelBtn != null)
            _translateModelBtn.setVisibility(downloaded ? View.VISIBLE : View.GONE);
        }
      });
    }
  }

  private void saveTranslateLangs()
  {
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(_ctx);
    prefs.edit()
        .putString(PREF_TRANSLATE_SRC, _translateSrcLang)
        .putString(PREF_TRANSLATE_DST, _translateDstLang)
        .apply();
  }

  private String resolveFallbackSourceLang()
  {
    if (_config != null)
    {
      Locale loc = Utils.resolveLayoutLocale(_config.current_layout_unmodified(), _config);
      if (loc != null && loc.getLanguage() != null && !loc.getLanguage().isEmpty())
        return loc.getLanguage();
    }
    return "vi";
  }

  private void showLanguagePicker(final boolean isSource)
  {
    final List<KeyboardTranslatorManager.LanguageOption> options =
        KeyboardTranslatorManager.getSupportedLanguages(_ctx, isSource);
    String[] labels = new String[options.size()];
    String cur = isSource ? _translateSrcLang : _translateDstLang;
    int checked = 0;
    for (int i = 0; i < options.size(); i++)
    {
      labels[i] = options.get(i).displayName;
      if (options.get(i).code.equals(cur))
        checked = i;
    }
    Context themedCtx = new ContextThemeWrapper(_ctx, R.style.appTheme);
    AlertDialog dialog = new AlertDialog.Builder(themedCtx)
        .setTitle(isSource ? R.string.translate_source_title : R.string.translate_target_title)
        .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
          @Override
          public void onClick(DialogInterface d, int which)
          {
            String chosen = options.get(which).code;
            if (isSource)
              _translateSrcLang = chosen;
            else
              _translateDstLang = chosen;
            saveTranslateLangs();
            updateTranslateLanguageButtons();
            scheduleTranslation();
            d.dismiss();
          }
        })
        .setNegativeButton(android.R.string.cancel, null)
        .create();
    if (_ctx instanceof InputMethodService)
      Utils.show_dialog_on_ime(dialog, (InputMethodService)_ctx);
    else
      dialog.show();
  }

  private void scheduleTranslation()
  {
    if (_translateDebounceRunnable != null)
      _translateHandler.removeCallbacks(_translateDebounceRunnable);
    final String raw = (_translateInput != null) ? _translateInput.getText().toString() : "";
    if (TextUtils.isEmpty(raw.trim()))
    {
      _translatorManager.cancelPending();
      _lastTranslatedText = "";
      setTranslateLoading(false);
      InputConnection targetIc = _host.getInputConnection();
      if (targetIc != null)
        targetIc.setComposingText("", 1);
      return;
    }
    // Respect Vietnamese Telex/VNI mid-syllable composition: slightly longer debounce if ending in tone key
    long delayMs = isMidVietnameseToneKey(raw) ? 550L : 300L;
    _translateDebounceRunnable = new Runnable() {
      @Override
      public void run()
      {
        runTranslateQuery(raw);
      }
    };
    _translateHandler.postDelayed(_translateDebounceRunnable, delayMs);
  }

  private boolean isMidVietnameseToneKey(String text)
  {
    if (_config == null || text.isEmpty())
      return false;
    String mode = _config.vietnameseModeName();
    if ("Off".equals(mode))
      return false;
    char last = Character.toLowerCase(text.charAt(text.length() - 1));
    if ("Telex".equals(mode))
      return last == 'w' || last == 's' || last == 'f' || last == 'r' || last == 'x' || last == 'j' || last == 'z';
    return last >= '0' && last <= '9';
  }

  private void runTranslateQuery(String raw)
  {
    setTranslateLoading(true);
    _translatorManager.translate(
        raw, _translateSrcLang, _translateDstLang, resolveFallbackSourceLang(),
        new KeyboardTranslatorManager.TranslateCallback() {
          @Override
          public void onDownloadingModel()
          {
            if (_mode == Mode.TRANSLATE)
              setTranslateLoading(true);
          }

          @Override
          public void onSuccess(String translatedText, String resolvedSourceLang)
          {
            if (_mode != Mode.TRANSLATE)
              return;
            _lastTranslatedText = (translatedText != null) ? translatedText : "";
            setTranslateLoading(false);
            InputConnection targetIc = _host.getInputConnection();
            if (targetIc != null)
              targetIc.setComposingText(_lastTranslatedText, 1);
          }

          @Override
          public void onError(String errorMessage)
          {
            if (_mode == Mode.TRANSLATE)
            {
              setTranslateLoading(false);
              if (!TextUtils.isEmpty(errorMessage))
                Toast.makeText(_ctx, errorMessage, Toast.LENGTH_SHORT).show();
            }
          }
        });
  }

  private void setTranslateLoading(boolean loading)
  {
    if (_translateCommitProgress != null)
      _translateCommitProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
    if (_translateCommitBtn != null)
      _translateCommitBtn.setImageResource(loading ? 0 : R.drawable.ic_toolbar_check);
  }

  private void commitTranslation(boolean keepTranslateMode)
  {
    String out = _lastTranslatedText;
    if (TextUtils.isEmpty(out) && _translateInput != null)
      out = _translateInput.getText().toString();
    InputConnection targetIc = _host.getInputConnection();
    if (targetIc != null && !TextUtils.isEmpty(out))
      targetIc.commitText(out, 1);
    clearTranslateState(true);
    if (!keepTranslateMode)
      setMode(Mode.KEYBOARD);
  }

  private void closeTranslateMode(boolean commitIfAny)
  {
    if (commitIfAny)
      commitTranslation(false);
    else
      setMode(Mode.KEYBOARD);
  }

  private void clearTranslateState(boolean keepComposingIfEmpty)
  {
    if (_translateDebounceRunnable != null)
      _translateHandler.removeCallbacks(_translateDebounceRunnable);
    _translatorManager.cancelPending();
    if (!keepComposingIfEmpty)
    {
      InputConnection targetIc = _host.getInputConnection();
      if (targetIc != null && !TextUtils.isEmpty(_lastTranslatedText))
        targetIc.finishComposingText();
    }
    _lastTranslatedText = "";
    setTranslateLoading(false);
    if (_translateInput != null)
      _translateInput.setText("");
  }

  private void openFloatingWebSearch()
  {
    _host.closePreviewIfAny();
    FloatingWebSearchLauncher.open(_ctx);
  }

  private void launchActivity(Class<?> cls)
  {
    _host.closePreviewIfAny();
    Intent i = new Intent(_ctx, cls);
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    _ctx.startActivity(i);
  }

  private static int withAlpha(int color, int alpha)
  {
    return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
  }
}
