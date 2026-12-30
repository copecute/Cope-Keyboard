package com.copecute.keyboard.prefs;

import android.content.Context;
import android.content.res.TypedArray;
import android.preference.DialogPreference;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import com.copecute.keyboard.R;

/*
 ** SlideBarPreference
 ** -
 ** Open a dialog showing a seekbar with +/- step buttons
 ** -
 ** xml attrs:
 **   android:defaultValue  Default value (float)
 **   min                   min value (float)
 **   max                   max value (float)
 ** -
 ** Summary field allow to show the current value using %f or %s flag
 */
public class SlideBarPreference extends DialogPreference
  implements SeekBar.OnSeekBarChangeListener
{
  private static final int STEPS = 100;

  private LinearLayout _layout;
  private TextView _textView;
  private SeekBar _seekBar;

  private float _min;
  private float _max;
  private float _value;

  private String _initialSummary;

  public SlideBarPreference(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    _initialSummary = getSummary().toString();
    _textView = new TextView(context);
    _textView.setPadding(48, 36, 48, 20);
    _textView.setGravity(Gravity.CENTER_HORIZONTAL);
    _textView.setTextSize(16f);
    _textView.setTypeface(null, android.graphics.Typeface.BOLD);

    _seekBar = new SeekBar(context);
    _seekBar.setOnSeekBarChangeListener(this);
    _seekBar.setMax(STEPS);
    _min = float_of_string(attrs.getAttributeValue(null, "min"));
    _value = _min;
    _max = Math.max(1f, float_of_string(attrs.getAttributeValue(null, "max")));

    Button minusBtn = new Button(context);
    minusBtn.setText("−");
    minusBtn.setBackgroundResource(R.drawable.ui_button_secondary_bg);
    minusBtn.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        int cur = _seekBar.getProgress();
        if (cur > 0)
          _seekBar.setProgress(cur - 1);
      }
    });

    Button plusBtn = new Button(context);
    plusBtn.setText("+");
    plusBtn.setBackgroundResource(R.drawable.ui_button_secondary_bg);
    plusBtn.setOnClickListener(new View.OnClickListener() {
      @Override
      public void onClick(View v)
      {
        int cur = _seekBar.getProgress();
        if (cur < STEPS)
          _seekBar.setProgress(cur + 1);
      }
    });

    float d = context.getResources().getDisplayMetrics().density;
    int btnSize = (int)(40 * d);
    LinearLayout row = new LinearLayout(context);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding((int)(16 * d), 0, (int)(16 * d), (int)(16 * d));
    row.addView(minusBtn, new LinearLayout.LayoutParams(btnSize, btnSize));
    LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    sbLp.setMargins((int)(8 * d), 0, (int)(8 * d), 0);
    row.addView(_seekBar, sbLp);
    row.addView(plusBtn, new LinearLayout.LayoutParams(btnSize, btnSize));

    _layout = new LinearLayout(getContext());
    _layout.setOrientation(LinearLayout.VERTICAL);
    _layout.addView(_textView);
    _layout.addView(row);
  }

  @Override
  public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser)
  {
    _value = roundTwoDecimals(_min + progress * (_max - _min) / (float)STEPS);
    updateText();
  }

  @Override
  public void onStartTrackingTouch(SeekBar seekBar)
  {
  }

  @Override
  public void onStopTrackingTouch(SeekBar seekBar)
  {
  }

  @Override
  protected void onSetInitialValue(boolean restorePersistedValue, Object defaultValue)
  {
    if (restorePersistedValue)
    {
      _value = getPersistedFloat(_min);
    }
    else
    {
      _value = (Float)defaultValue;
      persistFloat(_value);
    }
    _seekBar.setProgress(Math.round((_value - _min) * STEPS / (_max - _min)));
    updateText();
  }

  @Override
  protected Object onGetDefaultValue(TypedArray a, int index)
  {
    return (a.getFloat(index, _min));
  }

  @Override
  protected void onDialogClosed(boolean positiveResult)
  {
    if (positiveResult)
      persistFloat(_value);
    else
      _seekBar.setProgress(Math.round((getPersistedFloat(_min) - _min) * STEPS / (_max - _min)));

    updateText();
  }

  protected View onCreateDialogView()
  {
    ViewGroup parent = (ViewGroup)_layout.getParent();

    if (parent != null)
      parent.removeView(_layout);
    return (_layout);
  }

  private void updateText()
  {
    float rounded = roundTwoDecimals(_value);
    String f;
    if (_initialSummary.contains("%s"))
    {
      int cents = Math.round(rounded * 100f);
      String numStr = (cents % 10 == 0)
          ? String.format(java.util.Locale.US, "%.1f", cents / 100f)
          : String.format(java.util.Locale.US, "%.2f", cents / 100f);
      f = String.format(_initialSummary, numStr);
    }
    else
    {
      f = String.format(_initialSummary, rounded);
    }

    _textView.setText(f);
    setSummary(f);
  }

  private static float roundTwoDecimals(float v)
  {
    return Math.round(v * 100f) / 100f;
  }

  private static float float_of_string(String str)
  {
    if (str == null)
      return (0f);
    return (Float.parseFloat(str));
  }
}
