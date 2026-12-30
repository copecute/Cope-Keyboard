package com.copecute.keyboard;

import android.content.Context;
import android.os.Build.VERSION;
import android.util.AttributeSet;
import android.widget.EditText;

/**
 * EditText used inside the in-app floating keyboard preview so the user can
 * test typing, Telex/VNI, swipes, and cursor movement without summoning the
 * system keyboard over the preview.
 */
public class PreviewEditText extends EditText
{
  public interface SelectionListener
  {
    void onSelectionChanged(int oldSelStart, int newSelStart, int newSelEnd);
  }

  private SelectionListener _selectionListener;
  private int _lastSelStart = 0;

  public PreviewEditText(Context context)
  {
    super(context);
    init();
  }

  public PreviewEditText(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    init();
  }

  public PreviewEditText(Context context, AttributeSet attrs, int defStyleAttr)
  {
    super(context, attrs, defStyleAttr);
    init();
  }

  private void init()
  {
    if (VERSION.SDK_INT >= 21)
      setShowSoftInputOnFocus(false);
  }

  public void setSelectionListener(SelectionListener listener)
  {
    _selectionListener = listener;
  }

  @Override
  protected void onSelectionChanged(int selStart, int selEnd)
  {
    super.onSelectionChanged(selStart, selEnd);
    int old = _lastSelStart;
    _lastSelStart = selStart;
    if (_selectionListener != null)
      _selectionListener.onSelectionChanged(old, selStart, selEnd);
  }
}
