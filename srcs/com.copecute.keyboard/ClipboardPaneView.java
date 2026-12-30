package com.copecute.keyboard;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Gboard-style dual-grid clipboard pane:
 * - Left half: Recent items (text + screenshots/images)
 * - Right half: Pinned items
 * - Responsive columns per grid: 1 (narrow), 2 (phone), 3-4 (tablet)
 * - Multi-select mode with Select All & Delete
 * - Long-press menu with Paste, Pin/Unpin, Edit (text), Delete
 */
public final class ClipboardPaneView extends LinearLayout
    implements ClipboardHistoryService.OnClipboardHistoryChange
{
  private ClipboardHistoryService _service;
  private ClipboardPinStore _pinStore;

  private ImageButton _backBtn;
  private TextView _titleTv;
  private TextView _permBtn;
  private ClipboardHistoryCheckBox _historyToggle;
  private TextView _selectBtn;
  private TextView _selectAllBtn;
  private TextView _deleteSelectedBtn;
  private TextView _doneSelectBtn;
  private TextView _recentHeader;
  private TextView _pinnedHeader;
  private LinearLayout _recentGrid;
  private LinearLayout _pinnedGrid;

  private boolean _selectMode = false;
  private final Set<String> _selectedIds = new HashSet<String>();
  private int _colsPerGrid = 2;

  private int _colorKeyboard = 0xFF202124;
  private int _colorKey = 0xFF3A3A3C;
  private int _colorKeyActivated = 0xFF4F4F52;
  private int _colorLabel = 0xFFFFFFFF;
  private int _colorAccent = 0xFF8AB4F8;

  public ClipboardPaneView(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  @Override
  protected void onFinishInflate()
  {
    super.onFinishInflate();
    _service = ClipboardHistoryService.get_service(getContext());
    _pinStore = new ClipboardPinStore(getContext());

    _backBtn = (ImageButton)findViewById(R.id.clipboard_back_btn);
    _titleTv = (TextView)findViewById(R.id.clipboard_title_tv);
    _permBtn = (TextView)findViewById(R.id.clipboard_screenshot_perm_btn);
    _historyToggle = (ClipboardHistoryCheckBox)findViewById(R.id.clipboard_history_toggle);
    _selectBtn = (TextView)findViewById(R.id.clipboard_select_btn);
    _selectAllBtn = (TextView)findViewById(R.id.clipboard_select_all_btn);
    _deleteSelectedBtn = (TextView)findViewById(R.id.clipboard_delete_selected_btn);
    _doneSelectBtn = (TextView)findViewById(R.id.clipboard_done_select_btn);
    _recentHeader = (TextView)findViewById(R.id.clipboard_recent_header);
    _pinnedHeader = (TextView)findViewById(R.id.clipboard_pinned_header);
    _recentGrid = (LinearLayout)findViewById(R.id.clipboard_recent_grid);
    _pinnedGrid = (LinearLayout)findViewById(R.id.clipboard_pinned_grid);

    _backBtn.setOnClickListener(new OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        if (_selectMode)
        {
          exitSelectMode();
        }
        else
        {
          ClipboardHistoryService.ClipboardPasteCallback cb = ClipboardHistoryService.get_paste_callback();
          Config cfg = Config.globalConfig();
          if (cb instanceof Config.IKeyEventHandler)
            ((Config.IKeyEventHandler)cb).key_up(
                KeyValue.getKeyByName("switch_back_clipboard"), Pointers.Modifiers.EMPTY);
          else if (cfg != null && cfg.handler != null)
            cfg.handler.key_up(KeyValue.getKeyByName("switch_back_clipboard"), Pointers.Modifiers.EMPTY);
        }
      }
    });

    _permBtn.setOnClickListener(new OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        Intent i = new Intent(getContext(), ClipboardPermissionActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(i);
      }
    });

    _selectBtn.setOnClickListener(new OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        _selectMode = true;
        _selectedIds.clear();
        refresh();
      }
    });

    _doneSelectBtn.setOnClickListener(new OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        exitSelectMode();
      }
    });

    _selectAllBtn.setOnClickListener(new OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        toggleSelectAll();
      }
    });

    _deleteSelectedBtn.setOnClickListener(new OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        deleteSelectedItems();
      }
    });

    refreshColors();
    updateColsForWidth(getResources().getDisplayMetrics().widthPixels);
    refresh();
  }

  @Override
  protected void onAttachedToWindow()
  {
    super.onAttachedToWindow();
    if (_service != null)
    {
      _service.add_on_clipboard_history_change(this);
      _service.scanRecentScreenshots(true);
    }
    refreshColors();
    refresh();
  }

  @Override
  protected void onDetachedFromWindow()
  {
    if (_service != null)
      _service.remove_on_clipboard_history_change(this);
    super.onDetachedFromWindow();
  }

  @Override
  protected void onWindowVisibilityChanged(int visibility)
  {
    super.onWindowVisibilityChanged(visibility);
    if (visibility == View.VISIBLE)
    {
      if (_service != null)
        _service.scanRecentScreenshots(true);
      refreshColors();
      refresh();
    }
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh)
  {
    super.onSizeChanged(w, h, oldw, oldh);
    if (w > 0 && updateColsForWidth(w))
      refresh();
  }

  @Override
  public void on_clipboard_history_change()
  {
    refresh();
  }

  private boolean updateColsForWidth(int widthPx)
  {
    float d = getResources().getDisplayMetrics().density;
    float widthDp = widthPx / Math.max(1f, d);
    int newCols;
    if (widthDp < 330f)
      newCols = 1;
    else if (widthDp < 600f)
      newCols = 2;
    else if (widthDp < 840f)
      newCols = 3;
    else
      newCols = 4;
    if (newCols != _colsPerGrid)
    {
      _colsPerGrid = newCols;
      return true;
    }
    return false;
  }

  private void refreshColors()
  {
    Config cfg = Config.globalConfig();
    if (cfg != null && cfg.custom_theme != null)
    {
      CustomTheme ct = cfg.custom_theme;
      _colorKeyboard = ct.colorKeyboard;
      _colorKey = ct.colorKey;
      _colorKeyActivated = ct.colorKeyActivated;
      _colorLabel = ct.colorLabel;
      _colorAccent = ct.colorLabelActivated;
    }
    else
    {
      TypedArray ta = getContext().getTheme().obtainStyledAttributes(new int[]{
          R.attr.colorKeyboard, R.attr.colorKey, R.attr.colorKeyActivated,
          R.attr.colorLabel, R.attr.colorLabelActivated
      });
      _colorKeyboard = ta.getColor(0, _colorKeyboard);
      _colorKey = ta.getColor(1, _colorKey);
      _colorKeyActivated = ta.getColor(2, _colorKeyActivated);
      _colorLabel = ta.getColor(3, _colorLabel);
      _colorAccent = ta.getColor(4, _colorAccent);
      ta.recycle();
    }
    setBackgroundColor(_colorKeyboard);
    if (_backBtn != null)
      _backBtn.setImageTintList(ColorStateList.valueOf(_colorLabel));
    if (_titleTv != null)
      _titleTv.setTextColor(_colorLabel);
    if (_recentHeader != null)
      _recentHeader.setTextColor(withAlpha(_colorLabel, 190));
    if (_pinnedHeader != null)
      _pinnedHeader.setTextColor(withAlpha(_colorLabel, 190));
    if (_historyToggle != null)
      _historyToggle.setButtonTintList(ColorStateList.valueOf(_colorAccent));
  }

  private void exitSelectMode()
  {
    _selectMode = false;
    _selectedIds.clear();
    refresh();
  }

  private List<ClipboardHistoryService.ClipboardEntryItem> getRecentItems()
  {
    return (_service != null)
        ? _service.clear_expired_and_get_entries()
        : new ArrayList<ClipboardHistoryService.ClipboardEntryItem>();
  }

  private List<ClipboardHistoryService.ClipboardEntryItem> getPinnedItems()
  {
    return (_pinStore != null)
        ? _pinStore.getEntries()
        : new ArrayList<ClipboardHistoryService.ClipboardEntryItem>();
  }

  private void toggleSelectAll()
  {
    List<ClipboardHistoryService.ClipboardEntryItem> recent = getRecentItems();
    List<ClipboardHistoryService.ClipboardEntryItem> pinned = getPinnedItems();
    int total = recent.size() + pinned.size();
    if (_selectedIds.size() >= total && total > 0)
    {
      _selectedIds.clear();
    }
    else
    {
      for (ClipboardHistoryService.ClipboardEntryItem it : recent)
        _selectedIds.add("R:" + it.id);
      for (ClipboardHistoryService.ClipboardEntryItem it : pinned)
        _selectedIds.add("P:" + it.id);
    }
    refresh();
  }

  private void deleteSelectedItems()
  {
    if (_selectedIds.isEmpty())
      return;
    List<ClipboardHistoryService.ClipboardEntryItem> recent = getRecentItems();
    for (ClipboardHistoryService.ClipboardEntryItem it : recent)
    {
      if (_selectedIds.contains("R:" + it.id) && _service != null)
        _service.remove_history_entry_item(it);
    }
    List<ClipboardHistoryService.ClipboardEntryItem> pinned =
        new ArrayList<ClipboardHistoryService.ClipboardEntryItem>(getPinnedItems());
    for (ClipboardHistoryService.ClipboardEntryItem it : pinned)
    {
      if (_selectedIds.contains("P:" + it.id) && _pinStore != null)
        _pinStore.removeEntry(it);
    }
    exitSelectMode();
  }

  public void refresh()
  {
    if (_recentGrid == null || _pinnedGrid == null)
      return;
    float d = getResources().getDisplayMetrics().density;
    List<ClipboardHistoryService.ClipboardEntryItem> recent = getRecentItems();
    List<ClipboardHistoryService.ClipboardEntryItem> pinned = getPinnedItems();

    // Update top bar controls
    boolean hasPerm = ClipboardPermissionActivity.hasPermission(getContext());
    _permBtn.setVisibility((!_selectMode && !hasPerm) ? View.VISIBLE : View.GONE);
    stylePillButton(_permBtn, _colorKey, _colorLabel, d);

    _historyToggle.setVisibility(_selectMode ? View.GONE : View.VISIBLE);
    _selectBtn.setVisibility(_selectMode ? View.GONE : View.VISIBLE);
    _selectAllBtn.setVisibility(_selectMode ? View.VISIBLE : View.GONE);
    _deleteSelectedBtn.setVisibility(_selectMode ? View.VISIBLE : View.GONE);
    _doneSelectBtn.setVisibility(_selectMode ? View.VISIBLE : View.GONE);

    stylePillButton(_selectBtn, _colorKey, _colorLabel, d);
    stylePillButton(_doneSelectBtn, _colorAccent, _colorLabel, d);

    int totalCount = recent.size() + pinned.size();
    boolean allSelected = totalCount > 0 && _selectedIds.size() >= totalCount;
    _selectAllBtn.setText(allSelected ? R.string.clipboard_deselect_all : R.string.clipboard_select_all);
    stylePillButton(_selectAllBtn, _colorKey, _colorLabel, d);

    boolean anySelected = !_selectedIds.isEmpty();
    _deleteSelectedBtn.setEnabled(anySelected);
    _deleteSelectedBtn.setAlpha(anySelected ? 1f : 0.45f);
    stylePillButton(_deleteSelectedBtn, 0xFFDC2626, Color.WHITE, d);

    _titleTv.setText(_selectMode
        ? getContext().getString(R.string.clipboard_selected_count, _selectedIds.size())
        : getContext().getString(R.string.key_descr_clipboard));

    _recentHeader.setText(getContext().getString(R.string.clipboard_history_heading)
        + " (" + recent.size() + ")");
    _pinnedHeader.setText(getContext().getString(R.string.clipboard_pin_heading)
        + " (" + pinned.size() + ")");

    populateGrid(_recentGrid, recent, false, d);
    populateGrid(_pinnedGrid, pinned, true, d);
  }

  private void stylePillButton(TextView tv, int bg, int fg, float d)
  {
    GradientDrawable gd = new GradientDrawable();
    gd.setColor(bg);
    gd.setCornerRadius(14f * d);
    tv.setBackground(gd);
    tv.setTextColor(fg);
  }

  private void populateGrid(
      LinearLayout grid,
      List<ClipboardHistoryService.ClipboardEntryItem> items,
      boolean isPinned,
      float d)
  {
    grid.removeAllViews();
    if (items.isEmpty())
    {
      TextView empty = new TextView(getContext());
      empty.setText(isPinned ? R.string.clipboard_empty_pinned : R.string.clipboard_empty_recent);
      empty.setTextColor(withAlpha(_colorLabel, 130));
      empty.setTextSize(12f);
      empty.setGravity(Gravity.CENTER);
      empty.setPadding((int)(8 * d), (int)(24 * d), (int)(8 * d), (int)(24 * d));
      grid.addView(empty);
      return;
    }

    int gap = (int)(5 * d);
    for (int i = 0; i < items.size(); i += _colsPerGrid)
    {
      LinearLayout row = new LinearLayout(getContext());
      row.setOrientation(LinearLayout.HORIZONTAL);
      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      rlp.bottomMargin = gap;
      row.setLayoutParams(rlp);

      for (int c = 0; c < _colsPerGrid; c++)
      {
        int idx = i + c;
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, (int)(74 * d), 1f);
        if (c > 0)
          clp.setMarginStart(gap);

        if (idx < items.size())
        {
          View card = buildCard(items.get(idx), isPinned, d);
          row.addView(card, clp);
        }
        else
        {
          View spacer = new View(getContext());
          row.addView(spacer, clp);
        }
      }
      grid.addView(row);
    }
  }

  private View buildCard(
      final ClipboardHistoryService.ClipboardEntryItem item,
      final boolean isPinned,
      float d)
  {
    final String selKey = (isPinned ? "P:" : "R:") + item.id;
    final boolean isSelected = _selectMode && _selectedIds.contains(selKey);

    FrameLayout card = new FrameLayout(getContext());
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(isSelected ? _colorKeyActivated : _colorKey);
    bg.setCornerRadius(10f * d);
    if (isSelected)
      bg.setStroke((int)Math.max(2, 2f * d), _colorAccent);
    else
      bg.setStroke(1, withAlpha(_colorLabel, 28));
    card.setBackground(bg);

    int pad = (int)(7 * d);
    if (item.isImage())
    {
      ImageView iv = new ImageView(getContext());
      iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
      Bitmap bmp = BitmapFactory.decodeFile(item.imagePath);
      if (bmp != null)
        iv.setImageBitmap(bmp);
      FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
      int m = (int)(3 * d);
      ilp.setMargins(m, m, m, m);
      card.addView(iv, ilp);
    }
    else
    {
      TextView tv = new TextView(getContext());
      tv.setText(item.text);
      tv.setTextColor(_colorLabel);
      tv.setTextSize(12f);
      tv.setMaxLines(3);
      tv.setEllipsize(TextUtils.TruncateAt.END);
      tv.setGravity(Gravity.TOP | Gravity.START);
      tv.setPadding(pad, pad, pad, pad);
      card.addView(tv, new FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    if (_selectMode)
    {
      TextView badge = new TextView(getContext());
      badge.setText(isSelected ? "✓" : "");
      badge.setTextColor(Color.WHITE);
      badge.setTextSize(11f);
      badge.setGravity(Gravity.CENTER);
      GradientDrawable circle = new GradientDrawable();
      circle.setShape(GradientDrawable.OVAL);
      circle.setColor(isSelected ? _colorAccent : withAlpha(Color.BLACK, 90));
      circle.setStroke((int)Math.max(1, 1.5f * d), Color.WHITE);
      badge.setBackground(circle);
      int bSize = (int)(18 * d);
      FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(bSize, bSize, Gravity.TOP | Gravity.END);
      blp.setMargins((int)(4 * d), (int)(4 * d), (int)(4 * d), (int)(4 * d));
      card.addView(badge, blp);
    }

    card.setOnClickListener(new OnClickListener() {
      @Override
      public void onClick(View v)
      {
        vibrateTap();
        if (_selectMode)
        {
          if (_selectedIds.contains(selKey))
            _selectedIds.remove(selKey);
          else
            _selectedIds.add(selKey);
          refresh();
        }
        else
        {
          ClipboardHistoryService.paste_item(item);
        }
      }
    });

    card.setOnLongClickListener(new OnLongClickListener() {
      @Override
      public boolean onLongClick(View v)
      {
        vibrateTap();
        showItemMenu(item, isPinned);
        return true;
      }
    });

    return card;
  }

  private void showItemMenu(final ClipboardHistoryService.ClipboardEntryItem item, final boolean isPinned)
  {
    List<String> labels = new ArrayList<String>();
    final List<Runnable> actions = new ArrayList<Runnable>();

    labels.add(getContext().getString(R.string.clipboard_action_paste));
    actions.add(new Runnable() {
      @Override public void run() { ClipboardHistoryService.paste_item(item); }
    });

    labels.add(getContext().getString(isPinned ? R.string.clipboard_action_unpin : R.string.clipboard_action_pin));
    actions.add(new Runnable() {
      @Override
      public void run()
      {
        if (isPinned)
        {
          _pinStore.removeEntry(item);
        }
        else
        {
          _pinStore.addEntry(item);
          if (_service != null)
            _service.remove_history_entry_item(item);
        }
        refresh();
      }
    });

    if (!item.isImage())
    {
      labels.add(getContext().getString(R.string.clipboard_action_edit));
      actions.add(new Runnable() {
        @Override public void run() { showEditDialog(item, isPinned); }
      });
    }

    labels.add(getContext().getString(R.string.clipboard_action_delete));
    actions.add(new Runnable() {
      @Override
      public void run()
      {
        if (isPinned)
          _pinStore.removeEntry(item);
        else if (_service != null)
          _service.remove_history_entry_item(item);
        refresh();
      }
    });

    Context themedCtx = new ContextThemeWrapper(getContext(), R.style.appTheme);
    AlertDialog dialog = new AlertDialog.Builder(themedCtx)
        .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
          @Override
          public void onClick(DialogInterface d, int which)
          {
            actions.get(which).run();
          }
        })
        .create();
    showDialogSafe(dialog);
  }

  private void showEditDialog(final ClipboardHistoryService.ClipboardEntryItem item, final boolean isPinned)
  {
    Context themedCtx = new ContextThemeWrapper(getContext(), R.style.appTheme);
    final EditText input = new EditText(themedCtx);
    input.setText(item.text != null ? item.text : "");
    input.setSelection(input.getText().length());
    int pad = (int)(16 * getResources().getDisplayMetrics().density);
    FrameLayout wrapper = new FrameLayout(themedCtx);
    wrapper.setPadding(pad, pad / 2, pad, 0);
    wrapper.addView(input);

    AlertDialog dialog = new AlertDialog.Builder(themedCtx)
        .setTitle(R.string.clipboard_edit_title)
        .setView(wrapper)
        .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
          @Override
          public void onClick(DialogInterface d, int which)
          {
            String updated = input.getText().toString();
            if (isPinned)
              _pinStore.updateTextEntry(item, updated);
            else if (_service != null)
              _service.update_history_entry_text(item, updated);
            refresh();
          }
        })
        .setNegativeButton(android.R.string.cancel, null)
        .create();
    showDialogSafe(dialog);
  }

  private void showDialogSafe(AlertDialog dialog)
  {
    Context c = getContext();
    while (c instanceof ContextThemeWrapper)
    {
      if (c instanceof InputMethodService)
      {
        Utils.show_dialog_on_ime(dialog, (InputMethodService)c);
        return;
      }
      c = ((ContextThemeWrapper)c).getBaseContext();
    }
    if (c instanceof InputMethodService)
      Utils.show_dialog_on_ime(dialog, (InputMethodService)c);
    else if (getWindowToken() != null)
      Utils.show_dialog_on_ime(dialog, getWindowToken());
    else
      dialog.show();
  }

  private void vibrateTap()
  {
    Config cfg = Config.globalConfig();
    if (cfg != null)
      VibratorCompat.vibrate(this, cfg, VibratorCompat.Mode.TAP);
  }

  private static int withAlpha(int color, int alpha)
  {
    return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
  }
}
