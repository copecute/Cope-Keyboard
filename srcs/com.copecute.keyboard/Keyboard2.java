package com.copecute.keyboard;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.util.LogPrinter;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import juloo.cdict.Cdict;
import com.copecute.keyboard.dict.Dictionaries;
import com.copecute.keyboard.dict.DictionariesActivity;
import com.copecute.keyboard.dict.DictionarySwitcher;
import com.copecute.keyboard.suggestions.CandidatesView;
import com.copecute.keyboard.suggestions.Suggestions;

public class Keyboard2 extends InputMethodService
  implements SharedPreferences.OnSharedPreferenceChangeListener
{
  /** The view containing the keyboard and candidates view. */
  private ViewGroup _keyboard_container_view;
  private Keyboard2View _keyboard_layout_view;
  private CandidatesView _candidates_view;
  private KeyboardToolbarController _toolbarController;
  private Suggestions _suggestions;
  private KeyEventHandler _keyeventhandler;

  /** Installed and current locales. */
  private Dictionaries _dictionaries;
  private ViewGroup _emojiPane = null;
  private ViewGroup _clipboard_pane = null;
  private Handler _handler;

  private Config _config;

  private FoldStateTracker _foldStateTracker;

  /** Show the keyboard as soon as a window gets the focus, until this time.
      Static because the keyboard might not be running yet. */
  private static long _show_on_next_input_until = 0;

  void set_layout(KeyboardData l)
  {
    _keyboard_layout_view.setKeyboard(l);
    _keyeventhandler.layout_changed(l);
  }

  void incrTextLayout(int delta)
  {
    _config.incr_current_layout(delta);
    // Refresh action key labels for the newly selected layout BEFORE building the modified KeyboardData.
    KeyboardData targetLayout = _config.current_layout_unmodified();
    _config.editor_config.refreshActionKeys(getCurrentInputEditorInfo(), getResources(), this, targetLayout);
    // The active dictionary depends on the current layout.
    refresh_current_dictionary();
    refresh_candidates_view();
    set_layout(_config.current_layout());
  }

  void setSpecialLayout(KeyboardData l)
  {
    _config.set_special_layout(l);
    set_layout(l);
  }

  @Override
  public void onCreate()
  {
    super.onCreate();
    SharedPreferences prefs = DirectBootAwarePreferences.get_shared_preferences(this);
    _handler = new Handler(getMainLooper());
    _foldStateTracker = new FoldStateTracker(this);
    _dictionaries = Dictionaries.instance(this);
    Config.initGlobalConfig(prefs, getResources(),
        _foldStateTracker.isUnfolded(), _dictionaries);
    _config = Config.globalConfig();
    Receiver recvr = this.new Receiver();
    _suggestions = new Suggestions(recvr, _config);
    _suggestions.setUserDictionary(this);
    _keyeventhandler = new KeyEventHandler(_config, recvr, _suggestions);
    KeyValue.Stateful._handler = recvr;
    _config.handler = _keyeventhandler;
    prefs.registerOnSharedPreferenceChangeListener(this);
    Logs.set_debug_logs(getResources().getBoolean(R.bool.debug_logs));
    refreshSubtypeImm();
    create_keyboard_view();
    ClipboardHistoryService.on_startup(this, _keyeventhandler);
    _foldStateTracker.setChangedCallback(() -> { refresh_config(); });
  }

  @Override
  public void onDestroy() {
    if (_toolbarController != null)
      _toolbarController.destroy();
    super.onDestroy();

    _foldStateTracker.close();
  }

  private void create_keyboard_view()
  {
    _keyboard_container_view = (ViewGroup)inflate_view(R.layout.keyboard);
    _keyboard_layout_view = (Keyboard2View)_keyboard_container_view.findViewById(R.id.keyboard_view);
    _candidates_view = (CandidatesView)_keyboard_container_view.findViewById(R.id.candidates_view);
    _toolbarController = new KeyboardToolbarController(this, _keyboard_container_view,
        new KeyboardToolbarController.Host()
        {
          @Override
          public InputConnection getInputConnection()
          {
            return getCurrentInputConnection();
          }

          @Override
          public void dispatchKey(KeyValue kv)
          {
            if (kv != null)
              _keyeventhandler.key_up(kv, Pointers.Modifiers.EMPTY);
          }

          @Override
          public void hideKeyboard()
          {
            requestHideSelf(0);
          }

          @Override
          public void closePreviewIfAny()
          {
          }
        });
  }

  InputMethodManager get_imm()
  {
    return (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
  }

  private void refreshSubtypeImm()
  {
    _config.refresh_device_locale(getResources(), DeviceLocales.load(this));
  }

  private void refresh_current_dictionary()
  {
    _config.should_show_dictionary_switch =
      (_dictionaries.get_installed().size() > 0);
    String dict_name = _dictionaries.get_selected(_config);
    if (dict_name == null)
    {
      KeyboardData cur = _config.current_layout_unmodified();
      java.util.Locale layoutLocale = Utils.resolveLayoutLocale(cur, _config);
      dict_name = resolveBundledDictForLocale(layoutLocale);
      if (dict_name == null && _config.device_locales.default_ != null)
        dict_name = _config.device_locales.default_.dictionary;
    }
    _dictionaries.set_current_dictionary(_config, dict_name);
  }

  private String resolveBundledDictForLocale(java.util.Locale loc)
  {
    if (loc == null)
      return null;
    java.util.Set<String> installed = _dictionaries.get_installed();
    String lang = loc.getLanguage();
    String country = loc.getCountry();
    if (country != null && !country.isEmpty())
    {
      String full = lang + "_" + country;
      if (installed.contains(full))
        return full;
    }
    if ("en".equals(lang))
    {
      if (installed.contains("en_US")) return "en_US";
      if (installed.contains("en_GB")) return "en_GB";
    }
    if ("pt".equals(lang) && installed.contains("pt_BR")) return "pt_BR";
    if ("fa".equals(lang) && installed.contains("fa_IR")) return "fa_IR";
    if (installed.contains(lang))
      return lang;
    return null;
  }

  /** Remember and apply the dictionary chosen by the user for the current
      context. */
  private void select_dictionary(String dict_name)
  {
    _dictionaries.set_selected(_config, dict_name);
    refresh_current_dictionary();
    refresh_candidates_view();
  }

  private void refresh_candidates_view()
  {
    boolean should_show =
      _config.editor_config.should_show_candidates_view
      && !_config.split_layout;
    if (should_show)
    {
      _candidates_view.refresh_config(_config);
      _keyeventhandler.dictionary_changed();
    }
    _candidates_view.setVisibility(should_show ? View.VISIBLE : View.GONE);
    if (_toolbarController != null)
      _toolbarController.applyTheme(_config);
  }

  /** Might re-create the keyboard view. [set_layout()] and [setInputView()]
      must be called soon after. */
  private void refresh_config()
  {
    int prev_theme = _config.theme;
    String prev_custom_id = (_config.custom_theme != null) ? _config.custom_theme.id : null;
    _config.refresh(getResources(), _foldStateTracker.isUnfolded(), _dictionaries);
    refresh_current_dictionary();
    String cur_custom_id = (_config.custom_theme != null) ? _config.custom_theme.id : null;
    // Refreshing the theme config requires re-creating the views
    if (prev_theme != _config.theme
        || (prev_custom_id == null ? cur_custom_id != null : !prev_custom_id.equals(cur_custom_id))
        || _config.custom_theme != null)
    {
      create_keyboard_view();
      _emojiPane = null;
      _clipboard_pane = null;
      setInputView(_keyboard_container_view);
    }
    CustomTheme.applyContainerBackground(
        _keyboard_container_view, _config.custom_theme, _config.keyboardOpacity);
    _keyboard_layout_view.reset();
    refresh_candidates_view();
  }

  /** Show the keyboard when the window below the current one gets the focus
      back. Showing it right now would have no effect as the system hides the
      keyboard when the focus changes. If the keyboard is not running, the
      system starts it at that moment. */
  static void show_on_next_input()
  {
    // Some windows never start input, like the lock screen. Do not show the
    // keyboard later in an unrelated window.
    _show_on_next_input_until = SystemClock.uptimeMillis() + 3000;
  }

  /** Show the keyboard even if no text box is focused. */
  void show_self()
  {
    // No app has been connected to the keyboard yet.
    if (getCurrentInputEditorInfo() == null)
      return;
    if (VERSION.SDK_INT < 28)
      get_imm().showSoftInputFromInputMethod(getConnectionToken(), 0);
    else
      requestShowSelf(0);
  }

  @Override
  public void onStartInput(EditorInfo info, boolean restarting)
  {
    super.onStartInput(info, restarting);
    if (SystemClock.uptimeMillis() < _show_on_next_input_until)
    {
      _show_on_next_input_until = 0;
      show_self();
    }
  }

  @Override
  public void onStartInputView(EditorInfo info, boolean restarting)
  {
    _config.editor_config.refresh(info, getResources(), this, _config.current_layout());
    refresh_config();
    _config.editor_config.refreshActionKeys(info, getResources(), this, _config.current_layout());
    _config.refresh_special_layout(getResources());
    set_layout(_config.current_layout());
    _keyeventhandler.started();
    if (_toolbarController != null)
      _toolbarController.resetToKeyboard();
    setInputView(_keyboard_container_view);
    Logs.debug_startup_input_view(info, _config);
  }

  @Override
  public void setExtractViewShown(boolean shown){
      super.setExtractViewShown(false);
  }

  @Override
  public void setInputView(View v)
  {
    ViewParent parent = v.getParent();
    if (parent != null && parent instanceof ViewGroup)
      ((ViewGroup)parent).removeView(v);
    super.setInputView(v);
    updateSoftInputWindowLayoutParams();
    v.requestApplyInsets();
  }

  @Override
  public void updateFullscreenMode() {
    super.updateFullscreenMode();
    updateSoftInputWindowLayoutParams();
  }

  private void updateSoftInputWindowLayoutParams() {
    final Window window = getWindow().getWindow();
    // On API >= 35, Keyboard2View behaves as edge-to-edge
    // APIs 30 to 34 have visual artifact when edge-to-edge is enabled
    if (VERSION.SDK_INT >= 35)
    {
      WindowManager.LayoutParams wattrs = window.getAttributes();
      wattrs.layoutInDisplayCutoutMode =
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
      // Allow to draw behind system bars
      wattrs.setFitInsetsTypes(0);
      window.setDecorFitsSystemWindows(false);
    }
    updateLayoutHeightOf(window, ViewGroup.LayoutParams.MATCH_PARENT);
    final View inputArea = window.findViewById(android.R.id.inputArea);

    updateLayoutHeightOf(
            (View) inputArea.getParent(),
            isFullscreenMode()
                    ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT);
    updateLayoutGravityOf((View) inputArea.getParent(), Gravity.BOTTOM);

  }

  private static void updateLayoutHeightOf(final Window window, final int layoutHeight) {
    final WindowManager.LayoutParams params = window.getAttributes();
    if (params != null && params.height != layoutHeight) {
      params.height = layoutHeight;
      window.setAttributes(params);
    }
  }

  private static void updateLayoutHeightOf(final View view, final int layoutHeight) {
    final ViewGroup.LayoutParams params = view.getLayoutParams();
    if (params != null && params.height != layoutHeight) {
      params.height = layoutHeight;
      view.setLayoutParams(params);
    }
  }

  private static void updateLayoutGravityOf(final View view, final int layoutGravity) {
    final ViewGroup.LayoutParams lp = view.getLayoutParams();
    if (lp instanceof LinearLayout.LayoutParams) {
      final LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) lp;
      if (params.gravity != layoutGravity) {
        params.gravity = layoutGravity;
        view.setLayoutParams(params);
      }
    } else if (lp instanceof FrameLayout.LayoutParams) {
      final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) lp;
      if (params.gravity != layoutGravity) {
        params.gravity = layoutGravity;
        view.setLayoutParams(params);
      }
    }
  }

  @Override
  public void onCurrentInputMethodSubtypeChanged(InputMethodSubtype subtype)
  {
    refreshSubtypeImm();
    refresh_current_dictionary();
    refresh_candidates_view();
    set_layout(_config.current_layout());
  }

  @Override
  public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd)
  {
    super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
    _keyeventhandler.selection_updated(oldSelStart, newSelStart, newSelEnd);
    if ((oldSelStart == oldSelEnd) != (newSelStart == newSelEnd))
      _keyboard_layout_view.set_selection_state(newSelStart != newSelEnd);
  }

  @Override
  public void onFinishInputView(boolean finishingInput)
  {
    if (_keyeventhandler != null)
      _keyeventhandler.flushPendingWord();
    super.onFinishInputView(finishingInput);
    _keyboard_layout_view.reset();
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences _prefs, String _key)
  {
    boolean prevClipEnabled = _config.clipboard_history_enabled;
    refresh_config();
    if ("clipboard_history_enabled".equals(_key)
        && prevClipEnabled != _config.clipboard_history_enabled)
    {
      ClipboardHistoryService.on_history_enabled_changed(_config.clipboard_history_enabled);
    }
    set_layout(_config.current_layout());
  }

  @Override
  public boolean onEvaluateFullscreenMode()
  {
    /* Entirely disable fullscreen mode. */
    return false;
  }

  @Override
  public boolean onEvaluateInputViewShown()
  {
    // Since Android 16, this method returns [false] for unknown reasons.
    if (super.onEvaluateInputViewShown())
      return true;
    if (getResources().getConfiguration().hardKeyboardHidden
        == Configuration.HARDKEYBOARDHIDDEN_NO
        && _config.physical_keyboard_behavior.equals(
          ConfigPrefs.Physical_keyboard_behavior.Hide))
    {
      Logs.debug("Physical keyboard is present");
      return false;
    }
    return true;
  }

  public void launch_dictionaries_activity()
  {
    start_activity(DictionariesActivity.class);
  }

  /** Called from [onClick] attributes. */
  public void launch_dictionaries_activity(View v)
  {
    launch_dictionaries_activity();
  }

  void start_activity(Class cls)
  {
    Intent intent = new Intent(this, cls);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    startActivity(intent);
  }

  /** Not static */
  public class Receiver implements KeyEventHandler.IReceiver,
         KeyValue.Stateful.Symbol_provider, DictionarySwitcher.Callback
  {
    public void handle_event_key(KeyValue.Event ev)
    {
      switch (ev)
      {
        case CONFIG:
          start_activity(SettingsActivity.class);
          break;

        case SWITCH_TEXT:
          _config.set_special_layout(null);
          set_layout(_config.current_layout());
          break;

        case SWITCH_NUMERIC:
          setSpecialLayout(_config.load_numeric_layout(getResources()));
          break;

        case SWITCH_NUMERIC_SYMBOLS:
          setSpecialLayout(_config.load_numeric_symbols_layout(getResources()));
          break;

        case SWITCH_EMOJI:
          if (_emojiPane == null)
            _emojiPane = (ViewGroup)inflate_view(R.layout.emoji_pane);
          setInputView(_emojiPane);
          break;

        case SWITCH_CLIPBOARD:
          if (_clipboard_pane == null)
            _clipboard_pane = (ViewGroup)inflate_view(R.layout.clipboard_pane);
          setInputView(_clipboard_pane);
          break;

        case SWITCH_BACK_EMOJI:
        case SWITCH_BACK_CLIPBOARD:
          setInputView(_keyboard_container_view);
          if (_toolbarController != null)
            _toolbarController.resetToKeyboard();
          break;

        case CHANGE_METHOD_PICKER:
          get_imm().showInputMethodPicker();
          break;

        case CHANGE_METHOD_PREV:
          if (VERSION.SDK_INT < 28)
            get_imm().switchToLastInputMethod(getConnectionToken());
          else
            switchToPreviousInputMethod();
          break;

        case CHANGE_METHOD_NEXT:
          if (VERSION.SDK_INT < 28)
            get_imm().switchToNextInputMethod(getConnectionToken(), false);
          else
            switchToNextInputMethod(false);
          break;

        case ACTION:
          if (_toolbarController != null && _toolbarController.onTranslateActionKey())
            break;
          InputConnection conn = getCurrentInputConnection();
          if (conn != null)
            conn.performEditorAction(_config.editor_config.actionId);
          break;

        case SWITCH_FORWARD:
          incrTextLayout(1);
          break;

        case SWITCH_BACKWARD:
          incrTextLayout(-1);
          break;

        case SWITCH_GREEKMATH:
          setSpecialLayout(_config.load_numpad(getResources(), R.xml.greekmath));
          break;

        case CAPS_LOCK:
          set_shift_state(true, true);
          break;

        case SWITCH_VOICE_TYPING:
          if (_toolbarController != null && _toolbarController.openVoiceTyping())
            break;
          if (!VoiceImeSwitcher.switch_to_voice_ime(Keyboard2.this, get_imm(),
                Config.globalPrefs()))
            _config.shouldOfferVoiceTyping = false;
          break;

        case SWITCH_VOICE_TYPING_CHOOSER:
          VoiceImeSwitcher.choose_voice_ime(Keyboard2.this, get_imm(),
              Config.globalPrefs());
          break;

        case HIDE_SELF:
          Keyboard2.this.requestHideSelf(0);
          break;

        case CHANGE_DICTIONARY:
          new DictionarySwitcher(Keyboard2.this, _dictionaries, this).choose();
          break;
      }
    }

    public void set_shift_state(boolean state, boolean lock)
    {
      _keyboard_layout_view.set_shift_state(state, lock);
    }

    public void set_compose_pending(boolean pending)
    {
      _keyboard_layout_view.set_compose_pending(pending);
    }

    public void selection_state_changed(boolean selection_is_ongoing)
    {
      _keyboard_layout_view.set_selection_state(selection_is_ongoing);
    }

    public InputConnection getCurrentInputConnection()
    {
      if (_toolbarController != null && _toolbarController.isTranslateMode())
        return _toolbarController.getActiveInputConnection();
      return Keyboard2.this.getCurrentInputConnection();
    }

    public android.view.inputmethod.EditorInfo getCurrentInputEditorInfo()
    {
      return Keyboard2.this.getCurrentInputEditorInfo();
    }

    public Handler getHandler()
    {
      return _handler;
    }

    public void set_suggestions(Suggestions suggestions)
    {
      _candidates_view.set_candidates(suggestions);
    }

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

    public void on_change_dictionary(String dict_name)
    {
      select_dictionary(dict_name);
    }

    public void launch_dictionaries_activity()
    {
      Keyboard2.this.launch_dictionaries_activity();
    }
  }

  private IBinder getConnectionToken()
  {
    return getWindow().getWindow().getAttributes().token;
  }

  private View inflate_view(int layout)
  {
    return View.inflate(new ContextThemeWrapper(this, _config.theme), layout, null);
  }
}
