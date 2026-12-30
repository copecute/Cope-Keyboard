package com.copecute.keyboard;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONException;
import org.json.JSONObject;

public final class ClipboardHistoryService
{
  public static final class ClipboardEntryItem
  {
    public enum Type { TEXT, IMAGE }

    public final String id;
    public final Type type;
    public String text;
    public final String imagePath;
    public final String mimeType;
    public final long timestamp;
    public final long expiryTimestamp;

    public ClipboardEntryItem(
        String id, Type type, String text, String imagePath, String mimeType,
        long timestamp, long expiryTimestamp)
    {
      this.id = id;
      this.type = type;
      this.text = text;
      this.imagePath = imagePath;
      this.mimeType = mimeType;
      this.timestamp = timestamp;
      this.expiryTimestamp = expiryTimestamp;
    }

    public boolean isImage() { return type == Type.IMAGE && imagePath != null; }

    public JSONObject toJson()
    {
      JSONObject o = new JSONObject();
      try
      {
        o.put("id", id);
        o.put("type", type.name());
        if (text != null) o.put("text", text);
        if (imagePath != null) o.put("imagePath", imagePath);
        if (mimeType != null) o.put("mimeType", mimeType);
        o.put("timestamp", timestamp);
      }
      catch (JSONException _e) {}
      return o;
    }

    public static ClipboardEntryItem fromJson(JSONObject o)
    {
      if (o == null)
        return null;
      String typeStr = o.optString("type", "TEXT");
      Type t = "IMAGE".equals(typeStr) ? Type.IMAGE : Type.TEXT;
      String id = o.optString("id", String.valueOf(System.nanoTime()));
      String text = o.has("text") ? o.optString("text", null) : null;
      String imgPath = o.has("imagePath") ? o.optString("imagePath", null) : null;
      String mime = o.has("mimeType") ? o.optString("mimeType", "image/png") : "image/png";
      long ts = o.optLong("timestamp", System.currentTimeMillis());
      if (t == Type.IMAGE && (imgPath == null || !new File(imgPath).exists()))
        return null;
      if (t == Type.TEXT && text == null)
        return null;
      return new ClipboardEntryItem(id, t, text, imgPath, mime, ts, Long.MAX_VALUE);
    }

    public static ClipboardEntryItem fromLegacyText(String text)
    {
      return new ClipboardEntryItem(
          "pin_" + text.hashCode() + "_" + System.nanoTime(),
          Type.TEXT, text, null, null, System.currentTimeMillis(), Long.MAX_VALUE);
    }

    public ClipboardEntryItem copyAsPinned()
    {
      return new ClipboardEntryItem(
          "pin_" + System.nanoTime(),
          type, text, imagePath, mimeType, timestamp, Long.MAX_VALUE);
    }
  }

  /** Start the service on startup and start listening to clipboard changes. */
  public static void on_startup(Context ctx, ClipboardPasteCallback cb)
  {
    get_service(ctx);
    _paste_callback = cb;
  }

  /** Start the service if it hasn't been started before. Returns [null] if the
      feature is unsupported. */
  public static ClipboardHistoryService get_service(Context ctx)
  {
    if (VERSION.SDK_INT <= 11)
      return null;
    if (_service == null && ctx != null)
      _service = new ClipboardHistoryService(ctx);
    return _service;
  }

  public static Context get_app_context()
  {
    return (_service != null) ? _service._appContext : null;
  }

  public static void set_history_enabled(boolean e)
  {
    if (Config.globalConfig() != null)
      Config.globalConfig().set_clipboard_history_enabled(e);
    on_history_enabled_changed(e);
  }

  public static ClipboardPasteCallback get_paste_callback()
  {
    return _paste_callback;
  }

  public static void set_paste_callback(ClipboardPasteCallback cb)
  {
    _paste_callback = cb;
  }

  public static void on_history_enabled_changed(boolean e)
  {
    if (_service == null)
      return;
    if (e)
      _service.add_current_clip();
    else
      _service.clear_history();
  }

  /** Send the given string to the editor. */
  public static void paste(String clip)
  {
    if (_paste_callback != null)
      _paste_callback.paste_from_clipboard_pane(clip);
  }

  public static void paste_item(ClipboardEntryItem item)
  {
    if (_paste_callback == null || item == null)
      return;
    if (item.isImage())
      _paste_callback.paste_image_from_clipboard_pane(item.imagePath, item.mimeType);
    else if (item.text != null)
      _paste_callback.paste_from_clipboard_pane(item.text);
  }

  public static final int MAX_HISTORY_SIZE = 24;

  static ClipboardHistoryService _service = null;
  static ClipboardPasteCallback _paste_callback = null;

  final Context _appContext;
  final ClipboardManager _cm;
  final List<ClipboardEntryItem> _history;
  final Set<String> _seenMediaKeys = new HashSet<String>();
  final Handler _mainHandler = new Handler(Looper.getMainLooper());
  final ExecutorService _ioExecutor = Executors.newSingleThreadExecutor();
  final Set<OnClipboardHistoryChange> _listeners = new HashSet<OnClipboardHistoryChange>();
  boolean _screenshotObserverRegistered = false;
  long _serviceStartMs = System.currentTimeMillis();

  ClipboardHistoryService(Context ctx)
  {
    Context app = ctx.getApplicationContext();
    _appContext = (app != null) ? app : ctx;
    _history = new ArrayList<ClipboardEntryItem>();
    _cm = (ClipboardManager)_appContext.getSystemService(Context.CLIPBOARD_SERVICE);
    if (_cm != null)
      _cm.addPrimaryClipChangedListener(this.new SystemListener());
    registerScreenshotObserverIfPermitted();
  }

  public void onMediaPermissionGranted()
  {
    registerScreenshotObserverIfPermitted();
    scanRecentScreenshots(true);
  }

  public void registerScreenshotObserverIfPermitted()
  {
    if (_screenshotObserverRegistered || !ClipboardPermissionActivity.hasPermission(_appContext))
      return;
    try
    {
      ContentObserver observer = new ContentObserver(_mainHandler) {
        @Override
        public void onChange(boolean selfChange, Uri uri)
        {
          scanRecentScreenshots(false);
        }

        @Override
        public void onChange(boolean selfChange)
        {
          scanRecentScreenshots(false);
        }
      };
      _appContext.getContentResolver().registerContentObserver(
          MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer);
      _screenshotObserverRegistered = true;
      scanRecentScreenshots(false);
    }
    catch (Throwable _e) {}
  }

  public void scanRecentScreenshots(final boolean includeOlderRecent)
  {
    if (!isHistoryEnabled() || !ClipboardPermissionActivity.hasPermission(_appContext))
      return;
    _ioExecutor.execute(new Runnable() {
      @Override
      public void run()
      {
        try
        {
          ContentResolver cr = _appContext.getContentResolver();
          long cutoffSec = includeOlderRecent
              ? (System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(15)) / 1000L
              : (_serviceStartMs - 10000L) / 1000L;
          String[] projection;
          if (VERSION.SDK_INT >= 29)
          {
            projection = new String[]{
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATE_ADDED
            };
          }
          else
          {
            projection = new String[]{
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATA,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATE_ADDED
            };
          }
          Cursor c = cr.query(
              MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
              projection,
              MediaStore.Images.Media.DATE_ADDED + " >= ?",
              new String[]{ String.valueOf(cutoffSec) },
              MediaStore.Images.Media.DATE_ADDED + " DESC");
          if (c == null)
            return;
          try
          {
            int checked = 0;
            while (c.moveToNext() && checked < 10)
            {
              checked++;
              long id = c.getLong(0);
              String name = c.getString(1);
              String pathOrRel = c.getString(2);
              String mime = c.getString(3);
              if (!isLikelyScreenshot(name, pathOrRel))
                continue;
              String mediaKey = "ms_" + id;
              synchronized (_seenMediaKeys)
              {
                if (_seenMediaKeys.contains(mediaKey))
                  continue;
                _seenMediaKeys.add(mediaKey);
              }
              Uri contentUri = Uri.withAppendedPath(
                  MediaStore.Images.Media.EXTERNAL_CONTENT_URI, String.valueOf(id));
              copyUriAndAddImage(contentUri, mime != null ? mime : "image/png", mediaKey);
            }
          }
          finally { c.close(); }
        }
        catch (Throwable _e) {}
      }
    });
  }

  private static boolean isLikelyScreenshot(String name, String pathOrRel)
  {
    String n = (name != null) ? name.toLowerCase(Locale.ROOT) : "";
    String p = (pathOrRel != null) ? pathOrRel.toLowerCase(Locale.ROOT) : "";
    return p.contains("screenshot") || n.startsWith("screenshot");
  }

  private boolean isHistoryEnabled()
  {
    return (Config.globalConfig() != null)
        ? Config.globalConfig().clipboard_history_enabled
        : true;
  }

  public synchronized List<ClipboardEntryItem> clear_expired_and_get_entries()
  {
    long now_ms = System.currentTimeMillis();
    List<ClipboardEntryItem> dst = new ArrayList<ClipboardEntryItem>();
    Iterator<ClipboardEntryItem> it = _history.iterator();
    while (it.hasNext())
    {
      ClipboardEntryItem ent = it.next();
      if (ent.expiryTimestamp <= now_ms)
        it.remove();
      else
        dst.add(ent);
    }
    return dst;
  }

  public synchronized List<String> clear_expired_and_get_history()
  {
    List<ClipboardEntryItem> items = clear_expired_and_get_entries();
    List<String> dst = new ArrayList<String>(items.size());
    for (ClipboardEntryItem it : items)
    {
      if (!it.isImage() && it.text != null)
        dst.add(it.text);
    }
    return dst;
  }

  public synchronized void remove_history_entry_item(ClipboardEntryItem item)
  {
    if (item == null)
      return;
    for (int pos = _history.size() - 1; pos >= 0; pos--)
    {
      ClipboardEntryItem cur = _history.get(pos);
      if (cur.id.equals(item.id)
          || (!cur.isImage() && !item.isImage() && cur.text != null && cur.text.equals(item.text)))
      {
        _history.remove(pos);
      }
    }
    notifyListeners();
  }

  public synchronized void update_history_entry_text(ClipboardEntryItem item, String newText)
  {
    if (item == null || newText == null || item.isImage())
      return;
    for (ClipboardEntryItem cur : _history)
    {
      if (cur.id.equals(item.id))
      {
        cur.text = newText;
        break;
      }
    }
    notifyListeners();
  }

  /** This will call [on_clipboard_history_change]. */
  public synchronized void remove_history_entry(String clip)
  {
    int last_pos = _history.size() - 1;
    boolean last_pos_changed = false;
    for (int pos = last_pos; pos >= 0; pos--)
    {
      ClipboardEntryItem cur = _history.get(pos);
      if (cur.isImage() || cur.text == null || !cur.text.equals(clip))
        continue;
      if (pos == last_pos)
        last_pos_changed = true;
      _history.remove(pos);
    }
    if (last_pos_changed && _cm != null)
    {
      if (VERSION.SDK_INT >= 28)
        _cm.clearPrimaryClip();
      else
        _cm.setText("");
    }
    notifyListeners();
  }

  /** Add clipboard entries to the history, skipping consecutive duplicates and
      empty strings. */
  public synchronized void add_clip(String clip)
  {
    if (!isHistoryEnabled() || clip == null)
      return;
    int size = _history.size();
    if (clip.equals("") || (size > 0 && !_history.get(0).isImage() && clip.equals(_history.get(0).text)))
      return;
    if (size >= MAX_HISTORY_SIZE)
      _history.remove(size - 1);
    long now = System.currentTimeMillis();
    _history.add(0, new ClipboardEntryItem(
        "txt_" + now + "_" + System.nanoTime(),
        ClipboardEntryItem.Type.TEXT,
        clip,
        null,
        null,
        now,
        computeExpiryTimestamp(now)));
    notifyListeners();
  }

  private synchronized void add_image_entry(String path, String mimeType)
  {
    if (!isHistoryEnabled() || path == null)
      return;
    if (_history.size() >= MAX_HISTORY_SIZE)
      _history.remove(_history.size() - 1);
    long now = System.currentTimeMillis();
    _history.add(0, new ClipboardEntryItem(
        "img_" + now + "_" + System.nanoTime(),
        ClipboardEntryItem.Type.IMAGE,
        null,
        path,
        mimeType,
        now,
        computeExpiryTimestamp(now)));
    notifyListeners();
  }

  private long computeExpiryTimestamp(long nowMs)
  {
    int historyTtlMinutes = get_history_ttl_minutes();
    if (historyTtlMinutes >= 0)
      return nowMs + TimeUnit.MINUTES.toMillis(historyTtlMinutes);
    return Long.MAX_VALUE;
  }

  public synchronized void clear_history()
  {
    _history.clear();
    notifyListeners();
  }

  public synchronized void set_on_clipboard_history_change(OnClipboardHistoryChange l)
  {
    _listeners.clear();
    if (l != null)
      _listeners.add(l);
  }

  public synchronized void add_on_clipboard_history_change(OnClipboardHistoryChange l)
  {
    if (l != null)
      _listeners.add(l);
  }

  public synchronized void remove_on_clipboard_history_change(OnClipboardHistoryChange l)
  {
    _listeners.remove(l);
  }

  private void notifyListeners()
  {
    final List<OnClipboardHistoryChange> copy;
    synchronized (this)
    {
      copy = new ArrayList<OnClipboardHistoryChange>(_listeners);
    }
    if (Looper.myLooper() == Looper.getMainLooper())
    {
      for (OnClipboardHistoryChange l : copy)
        l.on_clipboard_history_change();
    }
    else
    {
      _mainHandler.post(new Runnable() {
        @Override
        public void run()
        {
          for (OnClipboardHistoryChange l : copy)
            l.on_clipboard_history_change();
        }
      });
    }
  }

  public static interface OnClipboardHistoryChange
  {
    public void on_clipboard_history_change();
  }

  /** Add what is currently in the system clipboard into the history. */
  void add_current_clip()
  {
    ClipData clip = get_current_clip(_cm);
    if (clip == null)
      return;
    ClipDescription desc = clip.getDescription();
    boolean hasImageMime = desc != null && desc.hasMimeType("image/*");
    int count = clip.getItemCount();
    for (int i = 0; i < count; i++)
    {
      ClipData.Item item = clip.getItemAt(i);
      Uri uri = item.getUri();
      if (uri != null && (hasImageMime || isImageUri(uri)))
      {
        final String key = "uri_" + uri.toString();
        synchronized (_seenMediaKeys)
        {
          if (_seenMediaKeys.contains(key))
            continue;
          _seenMediaKeys.add(key);
        }
        final Uri u = uri;
        _ioExecutor.execute(new Runnable() {
          @Override
          public void run()
          {
            copyUriAndAddImage(u, "image/png", key);
          }
        });
        continue;
      }
      CharSequence text = item.getText();
      if (text != null)
        add_clip(text.toString());
    }
  }

  private boolean isImageUri(Uri uri)
  {
    try
    {
      String type = _appContext.getContentResolver().getType(uri);
      return type != null && type.startsWith("image/");
    }
    catch (Throwable _e) { return false; }
  }

  private void copyUriAndAddImage(Uri uri, String fallbackMime, String dedupKey)
  {
    try
    {
      ContentResolver cr = _appContext.getContentResolver();
      String mime = cr.getType(uri);
      if (mime == null || !mime.startsWith("image/"))
        mime = fallbackMime;

      Bitmap bmp = null;
      InputStream in = cr.openInputStream(uri);
      if (in == null)
        return;
      try
      {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeStream(in, null, opts);
        in.close();

        int maxDim = Math.max(opts.outWidth, opts.outHeight);
        int sample = 1;
        while (maxDim / sample > 1280)
          sample *= 2;

        BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
        decodeOpts.inSampleSize = sample;
        in = cr.openInputStream(uri);
        if (in != null)
        {
          bmp = BitmapFactory.decodeStream(in, null, decodeOpts);
          in.close();
        }
      }
      catch (Throwable _e)
      {
        try { in.close(); } catch (Throwable _e2) {}
      }
      if (bmp == null)
        return;

      File dir = new File(_appContext.getFilesDir(), "clipboard_images");
      if (!dir.exists())
        dir.mkdirs();
      File outFile = new File(dir, "clip_" + System.currentTimeMillis() + ".png");
      FileOutputStream fos = new FileOutputStream(outFile);
      try
      {
        bmp.compress(Bitmap.CompressFormat.PNG, 92, fos);
        fos.flush();
      }
      finally
      {
        fos.close();
        bmp.recycle();
      }
      add_image_entry(outFile.getAbsolutePath(), "image/png");
    }
    catch (Throwable _e) {}
  }

  /** Read the text currently in the system clipboard. Returns [null] when the
      clipboard is empty or can't be read. */
  static String get_clipboard_text()
  {
    if (_service == null)
      return null;
    ClipData clip = get_current_clip(_service._cm);
    if (clip == null || clip.getItemCount() == 0)
      return null;
    CharSequence text = clip.getItemAt(0).getText();
    return text == null ? null : text.toString();
  }

  static ClipData get_current_clip(ClipboardManager cm)
  {
    try { return cm.getPrimaryClip(); } catch (Exception _e) { return null; }
  }

  int get_history_ttl_minutes()
  {
    if (Config.globalConfig() != null)
      return Config.globalConfig().clipboard_history_duration;
    return 30;
  }

  final class SystemListener implements ClipboardManager.OnPrimaryClipChangedListener
  {
    public SystemListener() {}

    @Override
    public void onPrimaryClipChanged()
    {
      add_current_clip();
    }
  }

  public interface ClipboardPasteCallback
  {
    public void paste_from_clipboard_pane(String content);
    public void paste_image_from_clipboard_pane(String imagePath, String mimeType);
  }
}
