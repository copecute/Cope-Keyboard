package com.copecute.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.Animatable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

public class LauncherActivity extends Activity implements Handler.Callback
{
  TextView _enabledBadge;
  TextView _selectedBadge;
  TextView _langValue;
  Button _btnEnable;
  Button _btnSelect;
  Button _btnSettings;
  /** Periodically restart the animations. */
  List<Animatable> _animations;
  Handler _handler;
  KeyboardPreviewOverlay _previewOverlay;

  @Override
  protected void attachBaseContext(Context newBase)
  {
    super.attachBaseContext(Utils.wrapAppLocale(newBase));
  }

  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    setContentView(R.layout.launcher_activity);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.launcher_toolbar), true, false);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.launcher_scroll), false, true);
    _enabledBadge = (TextView)findViewById(R.id.launcher_status_enabled_badge);
    _selectedBadge = (TextView)findViewById(R.id.launcher_status_selected_badge);
    _langValue = (TextView)findViewById(R.id.launcher_lang_value);
    _btnEnable = (Button)findViewById(R.id.launcher_btn_enable);
    _btnSelect = (Button)findViewById(R.id.launcher_btn_select);
    _btnSettings = (Button)findViewById(R.id.launcher_btn_settings);
    _handler = new Handler(getMainLooper(), this);
    _previewOverlay = KeyboardPreviewOverlay.attach(this);
    updateAppLanguageLabel();
  }

  private void updateAppLanguageLabel()
  {
    if (_langValue == null)
      return;
    String cur = Utils.getAppLanguage(this);
    String[] values = getResources().getStringArray(R.array.pref_app_language_values);
    String[] entries = getResources().getStringArray(R.array.pref_app_language_entries);
    String label = entries.length > 0 ? entries[0] : cur;
    for (int i = 0; i < values.length; i++)
    {
      if (values[i].equals(cur))
      {
        label = entries[i];
        break;
      }
    }
    _langValue.setText(label);
  }

  public void pick_app_language(View v)
  {
    final String[] values = getResources().getStringArray(R.array.pref_app_language_values);
    String[] entries = getResources().getStringArray(R.array.pref_app_language_entries);
    String cur = Utils.getAppLanguage(this);
    int checked = 0;
    for (int i = 0; i < values.length; i++)
    {
      if (values[i].equals(cur))
      {
        checked = i;
        break;
      }
    }
    new AlertDialog.Builder(this)
        .setTitle(R.string.pref_app_language_title)
        .setSingleChoiceItems(entries, checked, new DialogInterface.OnClickListener() {
          @Override
          public void onClick(DialogInterface dialog, int which)
          {
            Utils.setAppLanguage(LauncherActivity.this, values[which]);
            dialog.dismiss();
            recreate();
          }
        })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  @Override
  public void onStart()
  {
    super.onStart();
    _animations = new ArrayList<Animatable>();
    _animations.add(find_anim(R.id.launcher_anim_swipe));
    _animations.add(find_anim(R.id.launcher_anim_round_trip));
    _animations.add(find_anim(R.id.launcher_anim_circle));
    _handler.removeMessages(0);
    _handler.sendEmptyMessageDelayed(0, 500);
    updateImeStatusBadges();
  }

  @Override
  public void onResume()
  {
    super.onResume();
    updateImeStatusBadges();
  }

  @Override
  public void onWindowFocusChanged(boolean hasFocus)
  {
    super.onWindowFocusChanged(hasFocus);
    if (hasFocus)
      updateImeStatusBadges();
  }

  private void updateImeStatusBadges()
  {
    boolean isEnabled = Utils.isKeyboardEnabled(this);
    boolean isSelected = Utils.isKeyboardSelected(this);

    styleBadge(_enabledBadge, isEnabled,
        isEnabled ? R.string.launcher_status_enabled : R.string.launcher_status_not_enabled);
    styleBadge(_selectedBadge, isSelected,
        isSelected ? R.string.launcher_status_selected : R.string.launcher_status_not_selected);

    _btnEnable.setEnabled(true);
    _btnSelect.setEnabled(isEnabled);
    _btnSelect.setAlpha(isEnabled ? 1.0f : 0.45f);
    boolean canOpenSettings = isEnabled && isSelected;
    _btnSettings.setEnabled(canOpenSettings);
    _btnSettings.setAlpha(canOpenSettings ? 1.0f : 0.45f);
  }

  private void styleBadge(TextView badge, boolean ok, int textRes)
  {
    badge.setText(textRes);
    badge.setBackgroundColor(getResources().getColor(
        ok ? R.color.ui_status_ok_bg : R.color.ui_status_warn_bg));
    badge.setTextColor(getResources().getColor(
        ok ? R.color.ui_status_ok_fg : R.color.ui_status_warn_fg));
  }

  @Override
  public boolean handleMessage(Message _msg)
  {
    for (Animatable anim : _animations)
      anim.start();
    _handler.sendEmptyMessageDelayed(0, 3000);
    return true;
  }

  @Override
  public final boolean onCreateOptionsMenu(Menu menu)
  {
    getMenuInflater().inflate(R.menu.launcher_menu, menu);
    return true;
  }

  @Override
  public final boolean onOptionsItemSelected(MenuItem item)
  {
    if (item.getItemId() == R.id.btnLaunchSettingsActivity)
      launch_settings_activity(null);
    return super.onOptionsItemSelected(item);
  }

  public void launch_imesettings(View _btn)
  {
    startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
  }

  public void launch_imepicker(View v)
  {
    if (!Utils.isKeyboardEnabled(this))
      return;
    InputMethodManager imm =
      (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
    if (imm != null)
      imm.showInputMethodPicker();
  }

  public void launch_settings_activity(View v)
  {
    if (!Utils.isImeReady(this))
    {
      Toast.makeText(this, R.string.welcome_require_setup, Toast.LENGTH_SHORT).show();
      updateImeStatusBadges();
      return;
    }
    startActivity(new Intent(this, SettingsActivity.class));
  }

  @Override
  public void onBackPressed()
  {
    if (_previewOverlay != null && _previewOverlay.onBackPressed())
      return;
    super.onBackPressed();
  }

  @Override
  protected void onDestroy()
  {
    if (_previewOverlay != null)
      _previewOverlay.detach();
    super.onDestroy();
  }

  Animatable find_anim(int id)
  {
    ImageView img = (ImageView)findViewById(id);
    return (Animatable)img.getDrawable();
  }
}
