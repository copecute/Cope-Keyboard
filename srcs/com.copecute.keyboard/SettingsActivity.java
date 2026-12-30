package com.copecute.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Fragment;
import android.app.FragmentManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceFragment;
import android.preference.PreferenceGroup;
import android.preference.PreferenceManager;
import android.preference.PreferenceScreen;
import android.text.InputType;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.copecute.keyboard.dict.Dictionaries;
import com.copecute.keyboard.dict.DictionariesActivity;
import com.copecute.keyboard.prefs.JsonListPreference;

public class SettingsActivity extends Activity
  implements SharedPreferences.OnSharedPreferenceChangeListener
{
  public static final String EXTRA_XML_RES = "xml_res";
  public static final String EXTRA_TITLE_RES = "title_res";
  public static final String EXTRA_TITLE_TEXT = "title_text";
  public static final String EXTRA_LIVE_PREVIEW = "live_preview";

  private KeyboardPreviewOverlay _previewOverlay;
  private TextView _toolbarTitle;
  private SharedPreferences _prefs;
  private View _livePreviewContainer;
  private FrameLayout _livePreviewHost;
  private FoldStateTracker _foldStateTracker;
  private Config _liveConfig;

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
    // The preferences can't be read when in direct-boot mode. Avoid crashing
    // and don't allow changing the settings.
    // Run the config migration on this prefs as it might be different from the
    // one used by the keyboard, which have been migrated.
    try
    {
      _prefs = PreferenceManager.getDefaultSharedPreferences(this);
      Config.migrate(_prefs);
    }
    catch (Exception _e) { fallbackEncrypted(); return; }

    setContentView(R.layout.settings_activity);
    View toolbar = findViewById(R.id.settings_toolbar);
    Utils.applySystemBarInsetsPadding(toolbar, true, false);

    _toolbarTitle = (TextView)findViewById(R.id.settings_toolbar_title);
    _livePreviewContainer = findViewById(R.id.settings_live_preview_container);
    _livePreviewHost = (FrameLayout)findViewById(R.id.settings_live_preview_host);
    Utils.applySystemBarInsetsPadding(_livePreviewContainer, false, true);

    _foldStateTracker = new FoldStateTracker(this);
    _liveConfig = Config.createDetached(
        _prefs, getResources(), _foldStateTracker.isUnfolded(), Dictionaries.instance(this));
    _liveConfig.refresh_device_locale(getResources(), DeviceLocales.load(this));
    _liveConfig.handler = NOOP_HANDLER;

    findViewById(R.id.settings_back_btn).setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        handleNavigateBack();
      }
    });

    getFragmentManager().addOnBackStackChangedListener(
        new FragmentManager.OnBackStackChangedListener() {
          @Override
          public void onBackStackChanged()
          {
            syncToolbarAndLivePreview();
          }
        });

    if (savedInstanceState == null)
    {
      int xmlRes = getIntent().getIntExtra(EXTRA_XML_RES, R.xml.settings_root);
      int titleRes = getIntent().getIntExtra(EXTRA_TITLE_RES, R.string.settings_title);
      String titleText = getIntent().getStringExtra(EXTRA_TITLE_TEXT);
      boolean livePreview = getIntent().getBooleanExtra(EXTRA_LIVE_PREVIEW, false);
      getFragmentManager()
          .beginTransaction()
          .replace(R.id.settings_content,
              SettingsFragment.newInstance(xmlRes, titleRes, titleText, livePreview))
          .commit();
    }
    else
    {
      syncToolbarAndLivePreview();
    }

    _prefs.registerOnSharedPreferenceChangeListener(this);
    _previewOverlay = KeyboardPreviewOverlay.attach(this);
    syncToolbarAndLivePreview();
  }

  public void navigateTo(int xmlResId, int titleResId, boolean showLivePreview)
  {
    navigateTo(xmlResId, titleResId, null, showLivePreview);
  }

  public void navigateTo(int xmlResId, int titleResId, String titleText, boolean showLivePreview)
  {
    if (_previewOverlay != null && _previewOverlay.isOpen())
      _previewOverlay.close();
    Intent intent = new Intent(this, SettingsActivity.class);
    intent.putExtra(EXTRA_XML_RES, xmlResId);
    intent.putExtra(EXTRA_TITLE_RES, titleResId);
    if (titleText != null)
      intent.putExtra(EXTRA_TITLE_TEXT, titleText);
    intent.putExtra(EXTRA_LIVE_PREVIEW, showLivePreview);
    startActivity(intent);
  }

  private void syncToolbarAndLivePreview()
  {
    Fragment current = getFragmentManager().findFragmentById(R.id.settings_content);
    if (current instanceof SettingsFragment)
    {
      SettingsFragment sf = (SettingsFragment)current;
      if (_toolbarTitle != null)
      {
        String titleText = sf.getTitleText();
        if (titleText != null && !titleText.isEmpty())
          _toolbarTitle.setText(titleText);
        else
          _toolbarTitle.setText(sf.getTitleResId());
      }
      boolean live = sf.isShowLivePreview();
      if (_livePreviewContainer != null)
        _livePreviewContainer.setVisibility(live ? View.VISIBLE : View.GONE);
      if (_previewOverlay != null)
        _previewOverlay.setFabVisible(!live);
      if (live)
        renderLivePreview();
    }
  }

  private void renderLivePreview()
  {
    if (_liveConfig == null || _livePreviewHost == null)
      return;
    _liveConfig.refresh(getResources(), _foldStateTracker.isUnfolded(), Dictionaries.instance(this));
    _liveConfig.refresh_device_locale(getResources(), DeviceLocales.load(this));

    _livePreviewHost.removeAllViews();
    ViewGroup container = (ViewGroup)View.inflate(
        new ContextThemeWrapper(this, _liveConfig.theme),
        R.layout.keyboard, null);
    View candidates = container.findViewById(R.id.candidates_view);
    if (candidates != null)
      candidates.setVisibility(View.GONE);
    Keyboard2View kv = (Keyboard2View)container.findViewById(R.id.keyboard_view);
    kv.setConfig(_liveConfig);
    kv.setHandler(NOOP_HANDLER);
    kv.setIgnoreWindowInsets(true);
    kv.setKeyboard(_liveConfig.current_layout());
    CustomTheme.applyContainerBackground(
        container, _liveConfig.custom_theme, _liveConfig.keyboardOpacity);
    _livePreviewHost.addView(container);
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key)
  {
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(this, _prefs);
    if ("app_language".equals(key))
    {
      recreate();
      return;
    }
    if (_livePreviewContainer != null && _livePreviewContainer.getVisibility() == View.VISIBLE)
      renderLivePreview();
  }

  private void handleNavigateBack()
  {
    if (_previewOverlay != null && _previewOverlay.onBackPressed())
      return;
    if (getFragmentManager().getBackStackEntryCount() > 0)
    {
      getFragmentManager().popBackStack();
      return;
    }
    finish();
  }

  @Override
  public void onBackPressed()
  {
    if (_previewOverlay != null && _previewOverlay.onBackPressed())
      return;
    if (getFragmentManager().getBackStackEntryCount() > 0)
    {
      getFragmentManager().popBackStack();
      return;
    }
    super.onBackPressed();
  }

  void fallbackEncrypted()
  {
    finish();
  }

  @Override
  protected void onResume()
  {
    super.onResume();
    if (Utils.redirectToWelcomeIfNotReady(this))
      return;
    syncToolbarAndLivePreview();
  }

  @Override
  protected void onStop()
  {
    if (_prefs != null)
      DirectBootAwarePreferences.copy_preferences_to_protected_storage(this, _prefs);
    super.onStop();
  }

  @Override
  protected void onDestroy()
  {
    if (_prefs != null)
      _prefs.unregisterOnSharedPreferenceChangeListener(this);
    if (_foldStateTracker != null)
      _foldStateTracker.close();
    if (_previewOverlay != null)
      _previewOverlay.detach();
    super.onDestroy();
  }

  public static class SettingsFragment extends PreferenceFragment
  {
    private static final String ARG_XML = "xml_res";
    private static final String ARG_TITLE = "title_res";
    private static final String ARG_TITLE_TEXT = "title_text";
    private static final String ARG_LIVE_PREVIEW = "live_preview";
    private static final String DYNAMIC_LAYOUT_PREFIX = "dynamic_layout_lang_";

    public static SettingsFragment newInstance(
        int xmlResId, int titleResId, String titleText, boolean showLivePreview)
    {
      SettingsFragment frag = new SettingsFragment();
      Bundle args = new Bundle();
      args.putInt(ARG_XML, xmlResId);
      args.putInt(ARG_TITLE, titleResId);
      if (titleText != null)
        args.putString(ARG_TITLE_TEXT, titleText);
      args.putBoolean(ARG_LIVE_PREVIEW, showLivePreview);
      frag.setArguments(args);
      return frag;
    }

    public int getTitleResId()
    {
      Bundle args = getArguments();
      return (args != null) ? args.getInt(ARG_TITLE, R.string.settings_title) : R.string.settings_title;
    }

    public String getTitleText()
    {
      Bundle args = getArguments();
      return (args != null) ? args.getString(ARG_TITLE_TEXT, null) : null;
    }

    public boolean isShowLivePreview()
    {
      Bundle args = getArguments();
      return args != null && args.getBoolean(ARG_LIVE_PREVIEW, false);
    }

    @Override
    public void onCreate(Bundle savedInstanceState)
    {
      super.onCreate(savedInstanceState);
      Bundle args = getArguments();
      int xmlResId = (args != null) ? args.getInt(ARG_XML, R.xml.settings_root) : R.xml.settings_root;
      addPreferencesFromResource(xmlResId);

      boolean foldableDevice = FoldStateTracker.isFoldableDevice(getActivity());
      setEnabledIfFound("margin_bottom_portrait_unfolded", foldableDevice);
      setEnabledIfFound("margin_bottom_landscape_unfolded", foldableDevice);
      setEnabledIfFound("horizontal_margin_portrait_unfolded", foldableDevice);
      setEnabledIfFound("horizontal_margin_landscape_unfolded", foldableDevice);
      setEnabledIfFound("keyboard_height_unfolded", foldableDevice);
      setEnabledIfFound("keyboard_height_landscape_unfolded", foldableDevice);

      bindScreenNavigation("screen_languages", R.xml.settings_languages, R.string.pref_screen_languages_title, false);
      rebuildDynamicLayoutLanguagePrefs();
      bindScreenNavigation("screen_extra_keys", R.xml.settings_extra_keys, R.string.pref_extra_keys_title, false);
      bindScreenNavigation("screen_typing", R.xml.settings_typing, R.string.pref_screen_typing_title, false);
      bindScreenNavigation("screen_theme", R.xml.settings_theme, R.string.pref_screen_theme_title, true);
      bindScreenNavigation("screen_keyboard_height", R.xml.settings_keyboard_height, R.string.pref_keyboard_height_title, true);
      bindScreenNavigation("screen_margin_bottom", R.xml.settings_margin_bottom, R.string.pref_margin_bottom_title, true);
      bindScreenNavigation("screen_horizontal_margin", R.xml.settings_horizontal_margin, R.string.pref_horizontal_margin_title, true);
      bindScreenNavigation("screen_correction", R.xml.settings_correction, R.string.pref_screen_correction_title, false);
      bindScreenNavigation("screen_clipboard", R.xml.settings_clipboard, R.string.pref_screen_clipboard_title, false);
      bindScreenNavigation("screen_behavior", R.xml.settings_behavior, R.string.pref_screen_behavior_title, false);
      bindScreenNavigation("screen_web_search", R.xml.settings_web_search, R.string.pref_screen_web_search_title, false);
      bindScreenNavigation("screen_voice_typing", R.xml.settings_voice_typing, R.string.pref_screen_voice_title, false);
      bindScreenNavigation("screen_about", R.xml.settings_about, R.string.pref_screen_about_title, false);

      bindWebSearchPrefs();
      bindAboutPrefs();

      Preference themePairPref = findPreference("theme_pair");
      if (themePairPref != null)
      {
        themePairPref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            startActivity(new Intent(getActivity(), ThemePickerActivity.class));
            return true;
          }
        });
      }

      Preference dictPref = findPreference("open_dictionaries");
      if (dictPref != null)
      {
        dictPref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            startActivity(new Intent(getActivity(), DictionariesActivity.class));
            return true;
          }
        });
      }

      stylePreferenceHierarchy(getPreferenceScreen());
    }

    @Override
    public void onResume()
    {
      super.onResume();
      updateThemePairSummary();
      updateWebSearchSummaries();
      rebuildDynamicLayoutLanguagePrefs();
      Activity act = getActivity();
      if (act instanceof SettingsActivity)
        ((SettingsActivity)act).syncToolbarAndLivePreview();
    }

    private void rebuildDynamicLayoutLanguagePrefs()
    {
      if (getActivity() == null)
        return;
      PreferenceScreen root = getPreferenceScreen();
      if (root == null)
        return;
      Preference staticVn = findPreference("screen_vietnamese");
      if (staticVn != null)
        root.removePreference(staticVn);

      // Only populate on settings_root (where screen_languages exists)
      Preference langScreen = findPreference("screen_languages");
      if (langScreen == null)
        return;

      for (int i = root.getPreferenceCount() - 1; i >= 0; i--)
      {
        Preference p = root.getPreference(i);
        if (p.getKey() != null && p.getKey().startsWith(DYNAMIC_LAYOUT_PREFIX))
          root.removePreference(p);
      }

      SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getActivity());
      java.util.List<KeyboardData> loaded =
          com.copecute.keyboard.prefs.LayoutsPreference.load_from_preferences(getResources(), prefs);
      String rawLayouts = prefs.getString("layouts", "[\"system\"]");
      java.util.List<String> rawNames = new java.util.ArrayList<String>();
      try
      {
        org.json.JSONArray arr = new org.json.JSONArray(rawLayouts);
        for (int i = 0; i < arr.length(); i++)
          rawNames.add(String.valueOf(arr.get(i)));
      }
      catch (Exception _e) {}

      String[] allValues = getResources().getStringArray(R.array.pref_layout_values);
      String[] allEntries = getResources().getStringArray(R.array.pref_layout_entries);
      DeviceLocales dl = DeviceLocales.load(getActivity());
      int baseOrder = langScreen.getOrder();

      for (int i = 0; i < loaded.size(); i++)
      {
        KeyboardData kw = loaded.get(i);
        String rawId = (i < rawNames.size()) ? rawNames.get(i) : "system";
        boolean isVietnamese = (kw != null && kw.vietnamese);
        String displayTitle;
        if (kw == null)
        {
          // System layout
          String sysLocaleName = getString(R.string.pref_layout_e_system);
          if (!dl.installed.isEmpty())
          {
            DeviceLocales.Loc loc = dl.installed.get(0);
            if (loc.lang_tag != null)
            {
              java.util.Locale jloc = java.util.Locale.forLanguageTag(loc.lang_tag);
              String dname = jloc.getDisplayLanguage();
              if (dname != null && !dname.isEmpty())
                sysLocaleName = dname.substring(0, 1).toUpperCase() + dname.substring(1);
              if (loc.lang_tag.toLowerCase().startsWith("vi"))
                isVietnamese = true;
            }
          }
          displayTitle = sysLocaleName;
        }
        else if (kw.name != null && !kw.name.isEmpty())
        {
          displayTitle = kw.name;
        }
        else
        {
          displayTitle = resolveLayoutEntryLabel(rawId, allValues, allEntries);
        }

        final int targetXml = isVietnamese ? R.xml.settings_vietnamese : R.xml.settings_layout_language;
        final int targetSummary = isVietnamese
            ? R.string.pref_screen_vietnamese_summary
            : R.string.pref_layout_language_summary;
        final String titleCopy = displayTitle;

        Preference item = new Preference(getActivity());
        item.setKey(DYNAMIC_LAYOUT_PREFIX + i);
        item.setTitle(displayTitle);
        item.setSummary(targetSummary);
        item.setIcon(R.drawable.ic_settings_languages);
        item.setWidgetLayoutResource(R.layout.pref_screen_chevron);
        item.setLayoutResource(R.layout.pref_item_card);
        item.setOrder(baseOrder + 1 + i);
        item.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            Activity act = getActivity();
            if (act instanceof SettingsActivity)
              ((SettingsActivity)act).navigateTo(targetXml, R.string.pref_screen_languages_title, titleCopy, false);
            return true;
          }
        });
        root.addPreference(item);
      }

      // Keep subsequent items ordered cleanly after dynamic entries
      int offset = loaded.size() + 2;
      for (int i = 0; i < root.getPreferenceCount(); i++)
      {
        Preference p = root.getPreference(i);
        String k = p.getKey();
        if (k != null && !k.equals("screen_languages") && !k.startsWith(DYNAMIC_LAYOUT_PREFIX))
          p.setOrder(baseOrder + offset + i);
      }
    }

    private static String resolveLayoutEntryLabel(String rawId, String[] values, String[] entries)
    {
      for (int i = 0; i < values.length; i++)
      {
        if (values[i].equals(rawId))
          return entries[i];
      }
      return rawId;
    }

    private int _versionTapCount = 0;
    private long _lastVersionTapMs = 0L;

    private void bindAboutPrefs()
    {
      bindInfoDialogPref("about_tos", R.string.pref_about_tos_title, R.string.pref_about_tos_body);
      bindInfoDialogPref("about_privacy", R.string.pref_about_privacy_title, R.string.pref_about_privacy_body);
      bindInfoDialogPref("about_license", R.string.pref_about_license_title, R.string.pref_about_license_body);

      Preference versionPref = findPreference("about_version");
      if (versionPref != null && getActivity() != null)
      {
        String verName = "1.0";
        try
        {
          verName = getActivity().getPackageManager()
              .getPackageInfo(getActivity().getPackageName(), 0).versionName;
        }
        catch (Exception ignored) {}
        versionPref.setSummary(getString(R.string.pref_about_version_summary, verName));
        versionPref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            long now = android.os.SystemClock.uptimeMillis();
            if (now - _lastVersionTapMs > 1500L)
              _versionTapCount = 0;
            _lastVersionTapMs = now;
            _versionTapCount++;
            if (_versionTapCount >= 5)
            {
              _versionTapCount = 0;
              startActivity(new Intent(getActivity(), DeveloperActivity.class));
            }
            return true;
          }
        });
      }

      Preference authorPref = findPreference("about_author");
      if (authorPref != null && getActivity() != null)
      {
        authorPref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            try
            {
              startActivity(new Intent(Intent.ACTION_VIEW,
                  android.net.Uri.parse("https://github.com/copecute/Cope-Keyboard")));
            }
            catch (Exception _e) {}
            return true;
          }
        });
      }
    }

    private void bindInfoDialogPref(String key, final int titleRes, final int bodyRes)
    {
      Preference p = findPreference(key);
      if (p == null)
        return;
      p.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
        @Override
        public boolean onPreferenceClick(Preference preference)
        {
          if (getActivity() == null)
            return true;
          new AlertDialog.Builder(getActivity())
              .setTitle(titleRes)
              .setMessage(bodyRes)
              .setPositiveButton(android.R.string.ok, null)
              .show();
          return true;
        }
      });
    }

    private void bindWebSearchPrefs()
    {
      Preference urlPref = findPreference(FloatingWebSearchLauncher.PREF_URL);
      if (urlPref != null)
      {
        urlPref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            showWebSearchUrlDialog();
            return true;
          }
        });
      }

      Preference browserPref = findPreference(FloatingWebSearchLauncher.PREF_BROWSER);
      if (browserPref != null)
      {
        browserPref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            showWebSearchBrowserDialog();
            return true;
          }
        });
      }

      Preference testPref = findPreference("web_search_test");
      if (testPref != null)
      {
        testPref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
          @Override
          public boolean onPreferenceClick(Preference preference)
          {
            FloatingWebSearchLauncher.open(getActivity());
            return true;
          }
        });
      }

      updateWebSearchSummaries();
    }

    private void updateWebSearchSummaries()
    {
      if (getActivity() == null)
        return;
      SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getActivity());
      Preference urlPref = findPreference(FloatingWebSearchLauncher.PREF_URL);
      if (urlPref != null)
        urlPref.setSummary(prefs.getString(
            FloatingWebSearchLauncher.PREF_URL, FloatingWebSearchLauncher.DEFAULT_URL));

      Preference browserPref = findPreference(FloatingWebSearchLauncher.PREF_BROWSER);
      if (browserPref != null)
      {
        String pkg = prefs.getString(
            FloatingWebSearchLauncher.PREF_BROWSER, FloatingWebSearchLauncher.BROWSER_SYSTEM_DEFAULT);
        if (FloatingWebSearchLauncher.BROWSER_SYSTEM_DEFAULT.equals(pkg))
        {
          browserPref.setSummary(R.string.pref_web_search_browser_summary);
        }
        else
        {
          String label = pkg;
          for (FloatingWebSearchLauncher.ProviderOption opt :
              FloatingWebSearchLauncher.installedProviders(getActivity()))
          {
            if (pkg.equals(opt.packageName))
            {
              label = opt.label;
              break;
            }
          }
          browserPref.setSummary(label);
        }
      }
    }

    private void showWebSearchUrlDialog()
    {
      if (getActivity() == null)
        return;
      final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getActivity());
      final EditText input = new EditText(getActivity());
      input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
      input.setSingleLine(true);
      input.setText(prefs.getString(
          FloatingWebSearchLauncher.PREF_URL, FloatingWebSearchLauncher.DEFAULT_URL));

      new AlertDialog.Builder(getActivity())
          .setTitle(R.string.pref_web_search_url_title)
          .setView(input)
          .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which)
            {
              String val = input.getText().toString().trim();
              if (val.isEmpty())
                val = FloatingWebSearchLauncher.DEFAULT_URL;
              if (!val.startsWith("https://") && !val.startsWith("http://"))
                val = "https://" + val;
              prefs.edit().putString(FloatingWebSearchLauncher.PREF_URL, val).apply();
              updateWebSearchSummaries();
            }
          })
          .setNegativeButton(android.R.string.cancel, null)
          .show();
    }

    private void showWebSearchBrowserDialog()
    {
      if (getActivity() == null)
        return;
      final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getActivity());
      java.util.List<FloatingWebSearchLauncher.ProviderOption> providers =
          FloatingWebSearchLauncher.installedProviders(getActivity());
      final String[] values = new String[providers.size() + 1];
      final String[] labels = new String[providers.size() + 1];
      values[0] = FloatingWebSearchLauncher.BROWSER_SYSTEM_DEFAULT;
      labels[0] = getString(R.string.pref_web_search_browser_summary);
      for (int i = 0; i < providers.size(); i++)
      {
        values[i + 1] = providers.get(i).packageName;
        labels[i + 1] = providers.get(i).label;
      }
      String current = prefs.getString(
          FloatingWebSearchLauncher.PREF_BROWSER, FloatingWebSearchLauncher.BROWSER_SYSTEM_DEFAULT);
      int checked = 0;
      for (int i = 0; i < values.length; i++)
      {
        if (values[i].equals(current))
        {
          checked = i;
          break;
        }
      }
      new AlertDialog.Builder(getActivity())
          .setTitle(R.string.pref_web_search_browser_title)
          .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which)
            {
              prefs.edit().putString(FloatingWebSearchLauncher.PREF_BROWSER, values[which]).apply();
              updateWebSearchSummaries();
              dialog.dismiss();
            }
          })
          .setNegativeButton(android.R.string.cancel, null)
          .show();
    }

    private void updateThemePairSummary()
    {
      Preference themePairPref = findPreference("theme_pair");
      if (themePairPref == null || getActivity() == null)
        return;
      SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getActivity());
      String lightName = resolveThemeName(prefs, prefs.getString("theme_light", "light"));
      String darkName = resolveThemeName(prefs, prefs.getString("theme_dark", "dark"));
      themePairPref.setSummary(getString(R.string.pref_theme_pair_summary, lightName, darkName));
    }

    private String resolveThemeName(SharedPreferences prefs, String key)
    {
      if (key != null && key.startsWith(CustomTheme.THEME_PREFIX))
      {
        CustomTheme ct = CustomTheme.findById(prefs, key.substring(CustomTheme.THEME_PREFIX.length()));
        if (ct != null)
          return ct.name;
      }
      String[] values = getResources().getStringArray(R.array.builtin_theme_values);
      String[] entries = getResources().getStringArray(R.array.builtin_theme_entries);
      for (int i = 0; i < values.length; i++)
      {
        if (values[i].equals(key))
          return entries[i];
      }
      return key;
    }

    @Override
    public void onActivityCreated(Bundle savedInstanceState)
    {
      super.onActivityCreated(savedInstanceState);
      View root = getView();
      if (root == null)
        return;
      ListView list = (ListView)root.findViewById(android.R.id.list);
      if (list != null)
      {
        float d = getResources().getDisplayMetrics().density;
        list.setDivider(new ColorDrawable(android.graphics.Color.TRANSPARENT));
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        list.setCacheColorHint(android.graphics.Color.TRANSPARENT);
        list.setClipToPadding(false);
        int bottomPad = isShowLivePreview() ? (int)(16 * d) : (int)(88 * d);
        list.setPadding(0, (int)(10 * d), 0, bottomPad);
        if (!isShowLivePreview())
          Utils.applySystemBarInsetsPadding(list, false, true);
      }
    }

    private void bindScreenNavigation(
        String key, final int xmlResId, final int titleResId, final boolean showLivePreview)
    {
      Preference p = findPreference(key);
      if (p == null)
        return;
      p.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
        @Override
        public boolean onPreferenceClick(Preference preference)
        {
          Activity act = getActivity();
          if (act instanceof SettingsActivity)
            ((SettingsActivity)act).navigateTo(xmlResId, titleResId, showLivePreview);
          return true;
        }
      });
    }

    private void setEnabledIfFound(String key, boolean enabled)
    {
      Preference p = findPreference(key);
      if (p != null)
        p.setEnabled(enabled);
    }

    private void stylePreferenceHierarchy(PreferenceGroup group)
    {
      if (group == null)
        return;
      for (int i = 0; i < group.getPreferenceCount(); i++)
      {
        Preference p = group.getPreference(i);
        if (p instanceof PreferenceCategory)
        {
          p.setLayoutResource(R.layout.pref_category_header);
          stylePreferenceHierarchy((PreferenceGroup)p);
        }
        else if (p instanceof JsonListPreference)
        {
          p.setSelectable(false);
          stylePreferenceHierarchy((PreferenceGroup)p);
        }
        else if (p instanceof PreferenceGroup)
        {
          p.setLayoutResource(R.layout.pref_item_card);
          stylePreferenceHierarchy((PreferenceGroup)p);
        }
        else
        {
          p.setLayoutResource(R.layout.pref_item_card);
        }
      }
    }
  }
}
