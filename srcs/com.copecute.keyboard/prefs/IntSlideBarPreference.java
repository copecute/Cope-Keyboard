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
 ** IntSlideBarPreference
 ** -
 ** Open a dialog showing a seekbar with +/- step buttons
 ** -
 ** xml attrs:
 **   android:defaultValue  Default value (int)
 **   min                   min value (int)
 **   max                   max value (int)
 ** -
 ** Summary field allow to show the current value using %s flag
 */
public class IntSlideBarPreference extends DialogPreference
  implements SeekBar.OnSeekBarChangeListener
{
  private LinearLayout _layout;
  private TextView _textView;
  private SeekBar _seekBar;

  private int _min;
  private int _max;

  private String _initialSummary;

  public IntSlideBarPreference(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    _initialSummary = getSummary().toString();
    _min = attrs.getAttributeIntValue(null, "min", 0);
    _max = attrs.getAttributeIntValue(null, "max", 0);

    _textView = new TextView(context);
    _textView.setPadding(48, 36, 48, 20);
    _textView.setGravity(Gravity.CENTER_HORIZONTAL);
    _textView.setTextSize(16f);
    _textView.setTypeface(null, android.graphics.Typeface.BOLD);

    _seekBar = new SeekBar(context);
    _seekBar.setOnSeekBarChangeListener(this);
    _seekBar.setMax(_max - _min);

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
        if (cur < _seekBar.getMax())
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
    int value;

    if (restorePersistedValue)
    {
      value = getPersistedInt(_min);
    }
    else
    {
      value = (Integer)defaultValue;
      persistInt(value);
    }
    _seekBar.setProgress(value - _min);
    updateText();
  }

  @Override
  protected Object onGetDefaultValue(TypedArray a, int index)
  {
    return (a.getInt(index, _min));
  }

  @Override
  protected void onDialogClosed(boolean positiveResult)
  {
    if (positiveResult)
      persistInt(_seekBar.getProgress() + _min);
    else
      _seekBar.setProgress(getPersistedInt(_min) - _min);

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
    String f = String.format(_initialSummary, _seekBar.getProgress() + _min);

    _textView.setText(f);
    setSummary(f);
  }
}
