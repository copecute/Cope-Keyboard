package com.copecute.keyboard;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Developer Tools menu screen unlocked by tapping Version 5 times.
 * Displays a list of developer utilities; currently the first item opens the SQLite inspector.
 */
public class DeveloperActivity extends Activity
{
  @Override
  protected void attachBaseContext(Context newBase)
  {
    super.attachBaseContext(Utils.wrapAppLocale(newBase));
  }

  @Override
  protected void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    setContentView(R.layout.developer_activity);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.dev_toolbar), true, false);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.dev_scroll), false, true);

    findViewById(R.id.dev_back_btn).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { finish(); }
    });

    LinearLayout container = (LinearLayout)findViewById(R.id.dev_list_container);
    float d = getResources().getDisplayMetrics().density;

    container.addView(buildMenuItem(
        getString(R.string.dev_sqlite_section),
        getString(R.string.dev_sqlite_summary),
        d,
        new View.OnClickListener() {
          @Override
          public void onClick(View v)
          {
            startActivity(new Intent(DeveloperActivity.this, SqliteInspectorActivity.class));
          }
        }));
  }

  private View buildMenuItem(String title, String subtitle, float d, View.OnClickListener onClick)
  {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.VERTICAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setBackgroundResource(R.drawable.ui_list_row_bg);
    row.setClickable(true);
    row.setFocusable(true);
    int padH = (int)(16 * d);
    int padV = (int)(14 * d);
    row.setPadding(padH, padV, padH, padV);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = (int)(8 * d);
    row.setLayoutParams(lp);
    row.setOnClickListener(onClick);

    TextView tvTitle = new TextView(this);
    tvTitle.setText(title);
    tvTitle.setTextColor(getResources().getColor(R.color.ui_text_primary));
    tvTitle.setTextSize(16f);
    tvTitle.setTypeface(null, Typeface.BOLD);
    row.addView(tvTitle);

    if (subtitle != null && !subtitle.isEmpty())
    {
      TextView tvSub = new TextView(this);
      tvSub.setText(subtitle);
      tvSub.setTextColor(getResources().getColor(R.color.ui_text_secondary));
      tvSub.setTextSize(13f);
      tvSub.setPadding(0, (int)(4 * d), 0, 0);
      row.addView(tvSub);
    }

    return row;
  }
}
