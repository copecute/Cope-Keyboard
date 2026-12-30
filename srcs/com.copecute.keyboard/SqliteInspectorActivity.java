package com.copecute.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.copecute.keyboard.suggestions.UserDictionaryDb;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Live SQLite inspector for `cope_user_words.db` (`user_words` and `user_bigrams`).
 */
public class SqliteInspectorActivity extends Activity
{
  private String _activeTable = "user_words";
  private TextView _tabWords;
  private TextView _tabBigrams;
  private TextView _countTv;
  private EditText _searchEdit;
  private LinearLayout _rowsContainer;

  @Override
  protected void attachBaseContext(Context newBase)
  {
    super.attachBaseContext(Utils.wrapAppLocale(newBase));
  }

  @Override
  protected void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    setContentView(R.layout.developer_sqlite_activity);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.dev_toolbar), true, false);
    Utils.applySystemBarInsetsPadding(findViewById(R.id.dev_scroll), false, true);

    _tabWords = (TextView)findViewById(R.id.dev_tab_words);
    _tabBigrams = (TextView)findViewById(R.id.dev_tab_bigrams);
    _countTv = (TextView)findViewById(R.id.dev_count_tv);
    _searchEdit = (EditText)findViewById(R.id.dev_search_edit);
    _rowsContainer = (LinearLayout)findViewById(R.id.dev_rows_container);

    findViewById(R.id.dev_back_btn).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { finish(); }
    });
    findViewById(R.id.dev_clear_btn).setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { confirmClearTable(); }
    });
    _tabWords.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { selectTable("user_words"); }
    });
    _tabBigrams.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { selectTable("user_bigrams"); }
    });
    _searchEdit.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
      @Override public void afterTextChanged(Editable s) { reloadRows(); }
    });

    selectTable("user_words");
  }

  private void selectTable(String table)
  {
    _activeTable = table;
    boolean words = "user_words".equals(table);
    _tabWords.setSelected(words);
    _tabBigrams.setSelected(!words);
    int selFg = getResources().getColor(R.color.ui_fab_fg);
    int norFg = getResources().getColor(R.color.ui_text_primary);
    _tabWords.setTextColor(words ? selFg : norFg);
    _tabBigrams.setTextColor(!words ? selFg : norFg);
    reloadRows();
  }

  private void confirmClearTable()
  {
    new AlertDialog.Builder(this)
        .setTitle(R.string.dev_clear_table)
        .setMessage(getString(R.string.dev_clear_confirm, _activeTable))
        .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
          @Override
          public void onClick(DialogInterface dialog, int which)
          {
            try
            {
              SQLiteDatabase db = UserDictionaryDb.instance(SqliteInspectorActivity.this).getWritableDatabase();
              db.delete(_activeTable, null, null);
            }
            catch (Throwable _e) {}
            reloadRows();
          }
        })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private void reloadRows()
  {
    _rowsContainer.removeAllViews();
    String query = (_searchEdit.getText() != null)
        ? _searchEdit.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
    float d = getResources().getDisplayMetrics().density;
    SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
    int totalCount = 0;

    try
    {
      SQLiteDatabase db = UserDictionaryDb.instance(this).getReadableDatabase();
      if ("user_words".equals(_activeTable))
      {
        String sql = query.isEmpty()
            ? "SELECT token, count, penalty, last_used FROM user_words ORDER BY count DESC, last_used DESC LIMIT 200"
            : "SELECT token, count, penalty, last_used FROM user_words WHERE token_lower LIKE ? ORDER BY count DESC, last_used DESC LIMIT 200";
        String[] args = query.isEmpty() ? null : new String[]{ "%" + query + "%" };
        Cursor c = db.rawQuery(sql, args);
        try
        {
          while (c.moveToNext())
          {
            totalCount++;
            final String token = c.getString(0);
            int cnt = c.getInt(1);
            int pen = c.getInt(2);
            long lu = c.getLong(3);
            String meta = "count=" + cnt + " · penalty=" + pen + " · " + sdf.format(new Date(lu));
            _rowsContainer.addView(buildRowCard(token, meta, d, new Runnable() {
              @Override
              public void run()
              {
                try
                {
                  SQLiteDatabase wdb = UserDictionaryDb.instance(SqliteInspectorActivity.this).getWritableDatabase();
                  wdb.delete("user_words", "token = ?", new String[]{ token });
                }
                catch (Throwable _e) {}
                reloadRows();
              }
            }));
          }
        }
        finally { c.close(); }
      }
      else
      {
        String sql = query.isEmpty()
            ? "SELECT prev_lower, next_token, count, last_used FROM user_bigrams ORDER BY count DESC, last_used DESC LIMIT 200"
            : "SELECT prev_lower, next_token, count, last_used FROM user_bigrams WHERE prev_lower LIKE ? OR next_lower LIKE ? ORDER BY count DESC, last_used DESC LIMIT 200";
        String[] args = query.isEmpty() ? null : new String[]{ "%" + query + "%", "%" + query + "%" };
        Cursor c = db.rawQuery(sql, args);
        try
        {
          while (c.moveToNext())
          {
            totalCount++;
            final String prev = c.getString(0);
            final String next = c.getString(1);
            int cnt = c.getInt(2);
            long lu = c.getLong(3);
            String meta = "count=" + cnt + " · " + sdf.format(new Date(lu));
            _rowsContainer.addView(buildRowCard(prev + " → " + next, meta, d, new Runnable() {
              @Override
              public void run()
              {
                try
                {
                  SQLiteDatabase wdb = UserDictionaryDb.instance(SqliteInspectorActivity.this).getWritableDatabase();
                  wdb.delete("user_bigrams", "prev_lower = ? AND next_token = ?", new String[]{ prev, next });
                }
                catch (Throwable _e) {}
                reloadRows();
              }
            }));
          }
        }
        finally { c.close(); }
      }
    }
    catch (Throwable _e) {}

    _countTv.setText(getString(R.string.dev_row_count, totalCount));
    if (totalCount == 0)
    {
      TextView empty = new TextView(this);
      empty.setText(R.string.dev_empty);
      empty.setTextColor(getResources().getColor(R.color.ui_text_secondary));
      empty.setGravity(Gravity.CENTER);
      empty.setPadding(0, (int)(32 * d), 0, 0);
      _rowsContainer.addView(empty);
    }
  }

  private View buildRowCard(String primary, String meta, float d, final Runnable onDelete)
  {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setBackgroundResource(R.drawable.ui_list_row_bg);
    int pad = (int)(12 * d);
    row.setPadding(pad, (int)(10 * d), (int)(8 * d), (int)(10 * d));
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    rlp.bottomMargin = (int)(6 * d);
    row.setLayoutParams(rlp);

    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    TextView tv1 = new TextView(this);
    tv1.setText(primary);
    tv1.setTextColor(getResources().getColor(R.color.ui_text_primary));
    tv1.setTextSize(15f);
    tv1.setTypeface(null, Typeface.BOLD);
    col.addView(tv1);

    TextView tv2 = new TextView(this);
    tv2.setText(meta);
    tv2.setTextColor(getResources().getColor(R.color.ui_text_secondary));
    tv2.setTextSize(12f);
    col.addView(tv2);

    row.addView(col);

    ImageButton del = new ImageButton(this);
    del.setImageResource(R.drawable.ic_delete);
    del.setColorFilter(getResources().getColor(R.color.ui_text_secondary));
    del.setBackgroundResource(android.R.color.transparent);
    int btnSize = (int)(32 * d);
    del.setPadding((int)(6 * d), (int)(6 * d), (int)(6 * d), (int)(6 * d));
    del.setOnClickListener(new View.OnClickListener() {
      @Override public void onClick(View v) { onDelete.run(); }
    });
    row.addView(del, new LinearLayout.LayoutParams(btnSize, btnSize));
    return row;
  }
}
