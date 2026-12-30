package com.copecute.keyboard;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.CheckBox;
import android.widget.CompoundButton;

final class ClipboardHistoryCheckBox extends CheckBox
  implements CompoundButton.OnCheckedChangeListener
{
  public ClipboardHistoryCheckBox(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    boolean enabled = (Config.globalConfig() != null)
        ? Config.globalConfig().clipboard_history_enabled
        : DirectBootAwarePreferences.get_shared_preferences(ctx)
            .getBoolean("clipboard_history_enabled", true);
    setChecked(enabled);
    setOnCheckedChangeListener(this);
  }

  @Override
  public void onCheckedChanged(CompoundButton _v, boolean isChecked)
  {
    DirectBootAwarePreferences.get_shared_preferences(getContext())
        .edit().putBoolean("clipboard_history_enabled", isChecked).apply();
    ClipboardHistoryService.set_history_enabled(isChecked);
  }
}
