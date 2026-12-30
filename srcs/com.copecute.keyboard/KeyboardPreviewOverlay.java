package com.copecute.keyboard;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.copecute.keyboard.dict.Dictionaries;
import com.copecute.keyboard.dict.DictionariesActivity;
import com.copecute.keyboard.dict.DictionarySwitcher;
import com.copecute.keyboard.suggestions.CandidatesView;
import com.copecute.keyboard.suggestions.Suggestions;

/**
 * Attaches a persistent floating keyboard preview button and expandable live
 * keyboard preview sheet onto any Activity screen.
 */
public final class KeyboardPreviewOverlay
  implements SharedPreferences.OnSharedPreferenceChangeListener
{
  private final Activity _activity;
  private final SharedPreferences _prefs;
  private final Handler _handler;
  private final FoldStateTracker _foldStateTracker;
  private final Dictionaries _dictionaries;

  private final View _root;
  private final View _scrim;
  private final View _sheet;
  private final View _fab;
  private final TextView _layoutNameView;
  private final TextView _viModeBadge;
  private final TextView _switchLayoutBtn;
  private final PreviewEditText _input;
  private final FrameLayout _keyboardHost;

  private Config _previewConfig;
  private ViewGroup _keyboardContainer;
  private ViewGroup _emojiPane;
  private ViewGroup _clipboardPane;
  private Keyboard2View _keyboardView;
  private CandidatesView _candidatesView;
  private KeyboardToolbarController _toolbarController;
  private Suggestions _suggestions;
  private KeyEventHandler _keyEventHandler;
  private InputConnection _inputConnection;
  private ClipboardHistoryService.ClipboardPasteCallback _savedPasteCallback = null;
  private int _lastTheme = 0;
  private String _lastCustomThemeId = null;
  private boolean _isOpen = false;

  public static KeyboardPreviewOverlay attach(Activity activity)
  {
    return new KeyboardPreviewOverlay(activity);
  }

  private KeyboardPreviewOverlay(Activity activity)
  {
    _activity = activity;
    _handler = new Handler(Looper.getMainLooper());
    _prefs = PreferenceManager.getDefaultSharedPreferences(activity);
    _foldStateTracker = new FoldStateTracker(activity);
    _dictionaries = Dictionaries.instance(activity);

    ViewGroup content = (ViewGroup)activity.findViewById(android.R.id.content);
    _root = View.inflate(activity, R.layout.floating_preview_overlay, null);
    content.addView(_root, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT));

    _scrim = _root.findViewById(R.id.preview_scrim);
    _sheet = _root.findViewById(R.id.preview_sheet);
    _fab = _root.findViewById(R.id.preview_fab);
    _layoutNameView = (TextView)_root.findViewById(R.id.preview_layout_name);
    _viModeBadge = (TextView)_root.findViewById(R.id.preview_vi_mode_badge);
    _switchLayoutBtn = (TextView)_root.findViewById(R.id.preview_switch_layout_btn);
    _input = (PreviewEditText)_root.findViewById(R.id.preview_input);
    _keyboardHost = (FrameLayout)_root.findViewById(R.id.preview_keyboard_host);

    applySystemBarInsets();
    initPreviewConfig();
    setupActions();
    _prefs.registerOnSharedPreferenceChangeListener(this);
    _foldStateTracker.setChangedCallback(new Runnable() {
      @Override
      public void run()
      {
        if (_isOpen)
          refreshPreviewKeyboard(false);
      }
    });
  }

  private void applySystemBarInsets()
  {
    Utils.applySystemBarInsetsPadding(_root, false, true);
  }

  private void initPreviewConfig()
  {
    _previewConfig = Config.createDetached(
        _prefs, _activity.getResources(), _foldStateTracker.isUnfolded(), _dictionaries);
    _previewConfig.refresh_device_locale(
        _activity.getResources(), DeviceLocales.load(_activity));
    refreshDictionary();
    PreviewReceiver receiver = new PreviewReceiver();
    if (KeyValue.Stateful._handler == null)
      KeyValue.Stateful._handler = receiver;
    _suggestions = new Suggestions(receiver, _previewConfig);
    _suggestions.setUserDictionary(_activity);
    _keyEventHandler = new KeyEventHandler(_previewConfig, receiver, _suggestions);
    _previewConfig.handler = _keyEventHandler;
    _previewConfig.editor_config.refresh(createEditorInfo(), _activity.getResources());
  }

  private EditorInfo createEditorInfo()
  {
    EditorInfo info = new EditorInfo();
    info.inputType = android.text.InputType.TYPE_CLASS_TEXT
        | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE;
    info.imeOptions = EditorInfo.IME_ACTION_DONE;
    info.packageName = _activity.getPackageName();
    return info;
  }

  private void setupActions()
  {
    _fab.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v) { open(); }
    });
    _scrim.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v) { close(); }
    });
    _root.findViewById(R.id.preview_close_btn).setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v) { close(); }
    });
    _root.findViewById(R.id.preview_clear_btn).setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        _input.setText("");
        _keyEventHandler.started();
      }
    });
    _switchLayoutBtn.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        _previewConfig.incr_current_layout(1);
        refreshPreviewKeyboard(false);
      }
    });
    _viModeBadge.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v) { cycleVietnameseMode(); }
    });
    _input.setSelectionListener(new PreviewEditText.SelectionListener() {
      @Override
      public void onSelectionChanged(int oldSelStart, int newSelStart, int newSelEnd)
      {
        if (_isOpen && _keyEventHandler != null)
        {
          _keyEventHandler.selection_updated(oldSelStart, newSelStart, newSelEnd);
          if (_keyboardView != null && (oldSelStart == newSelStart) != (newSelStart != newSelEnd))
            _keyboardView.set_selection_state(newSelStart != newSelEnd);
        }
      }
    });
  }

  public void setFabVisible(boolean visible)
  {
    if (_fab != null && !_isOpen)
      _fab.setVisibility(visible ? View.VISIBLE : View.GONE);
  }

  public boolean isOpen()
  {
    return _isOpen;
  }

  public void open()
  {
    _isOpen = true;
    _fab.setVisibility(View.GONE);
    _scrim.setVisibility(View.VISIBLE);
    _sheet.setVisibility(View.VISIBLE);
    _input.requestFocus();
    _inputConnection = _input.onCreateInputConnection(createEditorInfo());
    ClipboardHistoryService.get_service(_activity);
    _savedPasteCallback = ClipboardHistoryService.get_paste_callback();
    ClipboardHistoryService.set_paste_callback(_keyEventHandler);
    refreshPreviewKeyboard(true);
    _keyEventHandler.started();
  }

  public void close()
  {
    if (!_isOpen)
      return;
    _isOpen = false;
    ClipboardHistoryService.set_paste_callback(_savedPasteCallback);
    _savedPasteCallback = null;
    _sheet.setVisibility(View.GONE);
    _scrim.setVisibility(View.GONE);
    _fab.setVisibility(View.VISIBLE);
  }

  public boolean onBackPressed()
  {
    if (_isOpen)
    {
      close();
      return true;
    }
    return false;
  }

  public void detach()
  {
    _prefs.unregisterOnSharedPreferenceChangeListener(this);
    _foldStateTracker.close();
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key)
  {
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(_activity, _prefs);
    if (_isOpen)
      refreshPreviewKeyboard(false);
  }

  private void cycleVietnameseMode()
  {
    String cur = _prefs.getString("vietnamese_typing_mode", "telex");
    String next;
    if ("telex".equals(cur)) next = "vni";
    else if ("vni".equals(cur)) next = "off";
    else next = "telex";
    _prefs.edit().putString("vietnamese_typing_mode", next).apply();
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(_activity, _prefs);
    refreshPreviewKeyboard(false);
  }

  private void refreshDictionary()
  {
    _previewConfig.should_show_dictionary_switch =
        (_previewConfig.device_locales != null
         && _previewConfig.device_locales.installed.size() > 0);
    String dictName = _dictionaries.get_selected(_previewConfig);
    if (dictName == null && _previewConfig.device_locales != null
        && _previewConfig.device_locales.default_ != null)
      dictName = _previewConfig.device_locales.default_.dictionary;
    _dictionaries.set_current_dictionary(_previewConfig, dictName);
  }

  public void refreshPreviewKeyboard(boolean forceReinflate)
  {
    _previewConfig.refresh(_activity.getResources(), _foldStateTracker.isUnfolded(), _dictionaries);
    _previewConfig.refresh_device_locale(_activity.getResources(), DeviceLocales.load(_activity));
    refreshDictionary();

    String curCustomId = (_previewConfig.custom_theme != null) ? _previewConfig.custom_theme.id : null;
    boolean customChanged = (_lastCustomThemeId == null)
        ? (curCustomId != null)
        : !(_lastCustomThemeId.equals(curCustomId));
    if (forceReinflate || _keyboardContainer == null || _lastTheme != _previewConfig.theme
        || customChanged || _previewConfig.custom_theme != null)
    {
      _lastTheme = _previewConfig.theme;
      _lastCustomThemeId = curCustomId;
      _emojiPane = null;
      _clipboardPane = null;
      _keyboardHost.removeAllViews();
      _keyboardContainer = (ViewGroup)View.inflate(
          new ContextThemeWrapper(_activity, _previewConfig.theme),
          R.layout.keyboard, null);
      _keyboardView = (Keyboard2View)_keyboardContainer.findViewById(R.id.keyboard_view);
      _candidatesView = (CandidatesView)_keyboardContainer.findViewById(R.id.candidates_view);
      _keyboardView.setConfig(_previewConfig);
      _keyboardView.setHandler(_keyEventHandler);
      _keyboardView.setIgnoreWindowInsets(true);
      View textEditBottom = _keyboardContainer.findViewById(R.id.text_edit_bottom_keyboard);
      if (textEditBottom != null)
        bindPaneKeyboardViews(textEditBottom);
      _candidatesView.setHandler(_keyEventHandler);
      _toolbarController = new KeyboardToolbarController(_activity, _keyboardContainer,
          new KeyboardToolbarController.Host()
          {
            @Override public InputConnection getInputConnection() { return _inputConnection; }
            @Override public void dispatchKey(KeyValue kv)
            {
              if (kv != null)
                _keyEventHandler.key_up(kv, Pointers.Modifiers.EMPTY);
            }
            @Override public void hideKeyboard() { close(); }
            @Override public void closePreviewIfAny() { close(); }
          });
      _keyboardHost.addView(_keyboardContainer);
    }

    CustomTheme.applyContainerBackground(
        _keyboardContainer, _previewConfig.custom_theme, _previewConfig.keyboardOpacity);

    KeyboardData layout = _previewConfig.current_layout();
    _keyboardView.setKeyboard(layout);
    _keyEventHandler.layout_changed(layout);

    boolean showCandidates = _previewConfig.editor_config.should_show_candidates_view
        && !_previewConfig.split_layout;
    if (showCandidates)
    {
      _candidatesView.refresh_config(_previewConfig);
      _keyEventHandler.dictionary_changed();
    }
    _candidatesView.setVisibility(showCandidates ? View.VISIBLE : View.GONE);
    if (_toolbarController != null)
      _toolbarController.applyTheme(_previewConfig);

    updateHeaderBadges();
  }

  private void bindPaneKeyboardViews(View v)
  {
    if (v instanceof Keyboard2View)
    {
      Keyboard2View kv = (Keyboard2View)v;
      kv.setConfig(_previewConfig);
      kv.setHandler(_keyEventHandler);
      kv.setIgnoreWindowInsets(true);
    }
    else if (v instanceof ViewGroup)
    {
      ViewGroup vg = (ViewGroup)v;
      for (int i = 0; i < vg.getChildCount(); i++)
        bindPaneKeyboardViews(vg.getChildAt(i));
    }
  }

  private void showHostPane(View pane)
  {
    if (pane == null)
      return;
    if (pane.getParent() instanceof ViewGroup)
      ((ViewGroup)pane.getParent()).removeView(pane);
    _keyboardHost.removeAllViews();
    _keyboardHost.addView(pane);
  }

  private void updateHeaderBadges()
  {
    KeyboardData active = _previewConfig.current_layout();
    String name = (active != null && active.name != null && !active.name.isEmpty())
        ? active.name : _activity.getString(R.string.preview_title);
    _layoutNameView.setText(name);

    boolean isVi = (active != null && active.vietnamese);
    _viModeBadge.setVisibility(isVi ? View.VISIBLE : View.GONE);
    if (isVi)
    {
      String mode = _prefs.getString("vietnamese_typing_mode", "telex");
      String label;
      if ("vni".equals(mode)) label = "VNI";
      else if ("off".equals(mode)) label = "QWERTY";
      else label = "Telex";
      _viModeBadge.setText(label);
    }
    _switchLayoutBtn.setVisibility(
        (_previewConfig.layouts != null && _previewConfig.layouts.size() > 1)
            ? View.VISIBLE : View.GONE);
  }

  private final class PreviewReceiver
    implements KeyEventHandler.IReceiver,
               KeyValue.Stateful.Symbol_provider,
               DictionarySwitcher.Callback
  {
    @Override
    public void handle_event_key(KeyValue.Event ev)
    {
      switch (ev)
      {
        case HIDE_SELF:
          close();
          break;
        case CONFIG:
          if (!(_activity instanceof SettingsActivity))
          {
            close();
            _activity.startActivity(new Intent(_activity, SettingsActivity.class));
          }
          else
          {
            close();
          }
          break;
        case SWITCH_TEXT:
          _previewConfig.set_special_layout(null);
          _keyboardView.setKeyboard(_previewConfig.current_layout());
          _keyEventHandler.layout_changed(_previewConfig.current_layout());
          break;
        case SWITCH_NUMERIC:
          KeyboardData num = _previewConfig.load_numeric_layout(_activity.getResources());
          _previewConfig.set_special_layout(num);
          _keyboardView.setKeyboard(num);
          _keyEventHandler.layout_changed(num);
          break;
        case SWITCH_NUMERIC_SYMBOLS:
          KeyboardData numSym = _previewConfig.load_numeric_symbols_layout(_activity.getResources());
          _previewConfig.set_special_layout(numSym);
          _keyboardView.setKeyboard(numSym);
          _keyEventHandler.layout_changed(numSym);
          break;
        case SWITCH_EMOJI:
          if (_emojiPane == null)
          {
            _emojiPane = (ViewGroup)View.inflate(
                new ContextThemeWrapper(_activity, _previewConfig.theme),
                R.layout.emoji_pane, null);
            EmojiGridView grid = (EmojiGridView)_emojiPane.findViewById(R.id.emoji_grid);
            if (grid != null)
              grid.setHandler(_keyEventHandler);
            bindPaneKeyboardViews(_emojiPane);
          }
          showHostPane(_emojiPane);
          break;
        case SWITCH_CLIPBOARD:
          if (_clipboardPane == null)
          {
            _clipboardPane = (ViewGroup)View.inflate(
                new ContextThemeWrapper(_activity, _previewConfig.theme),
                R.layout.clipboard_pane, null);
            bindPaneKeyboardViews(_clipboardPane);
          }
          showHostPane(_clipboardPane);
          break;
        case SWITCH_BACK_EMOJI:
        case SWITCH_BACK_CLIPBOARD:
          showHostPane(_keyboardContainer);
          if (_toolbarController != null)
            _toolbarController.resetToKeyboard();
          break;
        case SWITCH_GREEKMATH:
          KeyboardData gm = _previewConfig.load_numpad(_activity.getResources(), R.xml.greekmath);
          _previewConfig.set_special_layout(gm);
          _keyboardView.setKeyboard(gm);
          _keyEventHandler.layout_changed(gm);
          break;
        case SWITCH_FORWARD:
          _previewConfig.incr_current_layout(1);
          refreshPreviewKeyboard(false);
          break;
        case SWITCH_BACKWARD:
          _previewConfig.incr_current_layout(-1);
          refreshPreviewKeyboard(false);
          break;
        case CAPS_LOCK:
          set_shift_state(true, true);
          break;
        case ACTION:
          if (_toolbarController != null && _toolbarController.onTranslateActionKey())
            break;
          InputConnection ic = getCurrentInputConnection();
          if (ic != null)
            ic.commitText("\n", 1);
          break;
        case CHANGE_DICTIONARY:
          new DictionarySwitcher((android.content.Context)_activity, _dictionaries, this).choose();
          break;
        case SWITCH_VOICE_TYPING:
          if (_toolbarController != null)
            _toolbarController.openVoiceTyping();
          break;
        default:
          break;
      }
    }

    @Override
    public void set_shift_state(boolean state, boolean lock)
    {
      if (_keyboardView != null)
        _keyboardView.set_shift_state(state, lock);
    }

    @Override
    public void set_compose_pending(boolean pending)
    {
      if (_keyboardView != null)
        _keyboardView.set_compose_pending(pending);
    }

    @Override
    public void selection_state_changed(boolean selection_is_ongoing)
    {
      if (_keyboardView != null)
        _keyboardView.set_selection_state(selection_is_ongoing);
    }

    @Override
    public InputConnection getCurrentInputConnection()
    {
      if (_toolbarController != null && _toolbarController.isTranslateMode())
        return _toolbarController.getActiveInputConnection();
      if (_inputConnection == null && _input != null)
        _inputConnection = _input.onCreateInputConnection(createEditorInfo());
      return _inputConnection;
    }

    @Override
    public EditorInfo getCurrentInputEditorInfo()
    {
      return createEditorInfo();
    }

    @Override
    public Handler getHandler()
    {
      return _handler;
    }

    @Override
    public void set_suggestions(Suggestions suggestions)
    {
      if (_candidatesView != null)
        _candidatesView.set_candidates(suggestions);
    }

    @Override
    public String provide_stateful_key_symbol(KeyValue.Stateful q)
    {
      switch (q)
      {
        case Complete_first: return _suggestions.suggestions[0];
        case Complete_second: return _suggestions.suggestions[1];
        case Complete_third: return _suggestions.suggestions[2];
        case Complete_emoji: return _suggestions.emoji_suggestion;
      }
      return "";
    }

    @Override
    public void on_change_dictionary(String dict_name)
    {
      _dictionaries.set_selected(_previewConfig, dict_name);
      refreshPreviewKeyboard(false);
    }

    @Override
    public void launch_dictionaries_activity()
    {
      close();
      if (!(_activity instanceof DictionariesActivity))
        _activity.startActivity(new Intent(_activity, DictionariesActivity.class));
    }
  }
}
