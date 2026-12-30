package com.copecute.keyboard;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Persists pinned clipboard items (both text and images) in SharedPreferences,
 * remaining backward-compatible with legacy String-only JSONArray entries.
 */
public final class ClipboardPinStore
{
  private static final String PREF_FILE = "pinned_clipboards";
  private static final String PREF_KEY = "pinned";

  private final List<ClipboardHistoryService.ClipboardEntryItem> _entries =
      new ArrayList<ClipboardHistoryService.ClipboardEntryItem>();
  private SharedPreferences _store;

  public ClipboardPinStore(Context ctx)
  {
    try
    {
      _store = ctx.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE);
      load();
    }
    catch (Exception _e) {}
  }

  public List<ClipboardHistoryService.ClipboardEntryItem> getEntries()
  {
    return _entries;
  }

  public void addEntry(ClipboardHistoryService.ClipboardEntryItem item)
  {
    if (item == null)
      return;
    // Avoid exact duplicate
    for (ClipboardHistoryService.ClipboardEntryItem cur : _entries)
    {
      if (!item.isImage() && !cur.isImage()
          && item.text != null && item.text.equals(cur.text))
        return;
      if (item.isImage() && cur.isImage()
          && item.imagePath != null && item.imagePath.equals(cur.imagePath))
        return;
    }
    _entries.add(0, item.copyAsPinned());
    persist();
  }

  public void removeEntry(ClipboardHistoryService.ClipboardEntryItem item)
  {
    if (item == null)
      return;
    for (int i = _entries.size() - 1; i >= 0; i--)
    {
      if (_entries.get(i).id.equals(item.id))
        _entries.remove(i);
    }
    persist();
  }

  public void updateTextEntry(ClipboardHistoryService.ClipboardEntryItem item, String newText)
  {
    if (item == null || newText == null || item.isImage())
      return;
    for (ClipboardHistoryService.ClipboardEntryItem cur : _entries)
    {
      if (cur.id.equals(item.id))
      {
        cur.text = newText;
        break;
      }
    }
    persist();
  }

  private void load()
  {
    _entries.clear();
    if (_store == null)
      return;
    String raw = _store.getString(PREF_KEY, null);
    if (raw == null)
      return;
    try
    {
      JSONArray arr = new JSONArray(raw);
      for (int i = 0; i < arr.length(); i++)
      {
        Object obj = arr.opt(i);
        if (obj instanceof JSONObject)
        {
          ClipboardHistoryService.ClipboardEntryItem it =
              ClipboardHistoryService.ClipboardEntryItem.fromJson((JSONObject)obj);
          if (it != null)
            _entries.add(it);
        }
        else if (obj instanceof String)
        {
          _entries.add(ClipboardHistoryService.ClipboardEntryItem.fromLegacyText((String)obj));
        }
      }
    }
    catch (JSONException _e) {}
  }

  private void persist()
  {
    if (_store == null)
      return;
    JSONArray arr = new JSONArray();
    for (ClipboardHistoryService.ClipboardEntryItem it : _entries)
      arr.put(it.toJson());
    _store.edit().putString(PREF_KEY, arr.toString()).apply();
  }
}
