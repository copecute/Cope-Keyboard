package com.copecute.keyboard;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.preference.PreferenceManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Launches a Gboard-style floating Custom Tabs browser sheet using
 * EXTRA_INITIAL_ACTIVITY_HEIGHT_PX with fallback to the regular browser.
 */
@SuppressLint("QueryPermissionsNeeded")
public final class FloatingWebSearchLauncher
{
  public static final String PREF_URL = "web_search_url";
  public static final String PREF_HEIGHT = "web_search_height";
  public static final String PREF_BROWSER = "web_search_browser";
  public static final String DEFAULT_URL = "https://www.google.com";
  public static final int DEFAULT_HEIGHT_PERCENT = 90;
  public static final String BROWSER_SYSTEM_DEFAULT = "system";

  private static final String CUSTOM_TABS_SERVICE_ACTION =
      "android.support.customtabs.action.CustomTabsService";
  private static final String SERVICE_DESCRIPTOR =
      "android.support.customtabs.ICustomTabsService";
  private static final String CALLBACK_DESCRIPTOR =
      "android.support.customtabs.ICustomTabsCallback";
  private static final long CONNECTION_TIMEOUT_MS = 2500L;
  private static final int TRANSACTION_WARMUP = 2;
  private static final int TRANSACTION_NEW_SESSION = 3;
  private static final int CALLBACK_EXTRA_WITH_RESULT = 7;
  private static final int CALLBACK_GET_INTERFACE_VERSION = 16777215;
  private static final int CALLBACK_INTERFACE_VERSION = 1;

  private static final String EXTRA_SESSION =
      "android.support.customtabs.extra.SESSION";
  private static final String EXTRA_TITLE_VISIBILITY =
      "android.support.customtabs.extra.TITLE_VISIBILITY";
  private static final String EXTRA_ENABLE_INSTANT_APPS =
      "android.support.customtabs.extra.EXTRA_ENABLE_INSTANT_APPS";
  private static final String EXTRA_INITIAL_ACTIVITY_HEIGHT_PX =
      "androidx.browser.customtabs.extra.INITIAL_ACTIVITY_HEIGHT_PX";
  private static final String EXTRA_ACTIVITY_HEIGHT_RESIZE_BEHAVIOR =
      "androidx.browser.customtabs.extra.ACTIVITY_HEIGHT_RESIZE_BEHAVIOR";

  public static final class ProviderOption
  {
    public final String packageName;
    public final String label;

    ProviderOption(String packageName, String label)
    {
      this.packageName = packageName;
      this.label = label;
    }
  }

  private FloatingWebSearchLauncher() {}

  public static boolean open(Context context)
  {
    if (context == null)
      return false;
    Context app = context.getApplicationContext();
    Context launchCtx = (app != null) ? app : context;
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(launchCtx);
    String url = sanitizeUrl(prefs.getString(PREF_URL, DEFAULT_URL));
    int heightPercent = Math.max(50, Math.min(100, prefs.getInt(PREF_HEIGHT, DEFAULT_HEIGHT_PERCENT)));
    String browser = prefs.getString(PREF_BROWSER, BROWSER_SYSTEM_DEFAULT);

    try
    {
      List<String> candidates = launchCandidates(launchCtx, browser, url);
      for (String pkg : candidates)
      {
        OneShotLaunch launch = new OneShotLaunch(launchCtx, pkg, url, heightPercent, browser);
        if (launch.bind())
          return true;
      }
      return openRegularBrowser(launchCtx, url, browser);
    }
    catch (Throwable _e)
    {
      return openRegularBrowser(launchCtx, url, browser);
    }
  }

  public static List<ProviderOption> installedProviders(Context context)
  {
    Map<String, String> providers = new LinkedHashMap<String, String>();
    if (context == null)
      return new ArrayList<ProviderOption>();
    try
    {
      PackageManager pm = context.getPackageManager();
      Intent query = new Intent(CUSTOM_TABS_SERVICE_ACTION);
      for (ResolveInfo service : pm.queryIntentServices(query, PackageManager.MATCH_ALL))
      {
        if (service.serviceInfo == null || service.serviceInfo.packageName == null)
          continue;
        String pkg = service.serviceInfo.packageName;
        if (!providers.containsKey(pkg))
          providers.put(pkg, applicationLabel(pm, pkg));
      }
    }
    catch (Throwable _e) {}

    List<ProviderOption> result = new ArrayList<ProviderOption>();
    for (Map.Entry<String, String> e : providers.entrySet())
      result.add(new ProviderOption(e.getKey(), e.getValue()));
    Collections.sort(result, new Comparator<ProviderOption>() {
      @Override
      public int compare(ProviderOption l, ProviderOption r)
      {
        return l.label.compareToIgnoreCase(r.label);
      }
    });
    return result;
  }

  private static String sanitizeUrl(String raw)
  {
    if (raw == null)
      return DEFAULT_URL;
    String s = raw.trim();
    if (s.isEmpty())
      return DEFAULT_URL;
    if (!s.startsWith("https://") && !s.startsWith("http://"))
      s = "https://" + s;
    return s;
  }

  private static List<String> launchCandidates(Context ctx, String selectedProvider, String url)
  {
    List<String> result = new ArrayList<String>();
    if (selectedProvider != null && !BROWSER_SYSTEM_DEFAULT.equals(selectedProvider))
      result.add(selectedProvider);
    String defPkg = resolveDefaultBrowserPackage(ctx, url);
    if (defPkg != null && !result.contains(defPkg))
      result.add(defPkg);
    for (ProviderOption opt : installedProviders(ctx))
    {
      if (!result.contains(opt.packageName))
        result.add(opt.packageName);
    }
    return result;
  }

  private static String resolveDefaultBrowserPackage(Context ctx, String url)
  {
    try
    {
      ResolveInfo resolved = ctx.getPackageManager().resolveActivity(
          new Intent(Intent.ACTION_VIEW, Uri.parse(url)),
          PackageManager.MATCH_DEFAULT_ONLY);
      if (resolved == null || resolved.activityInfo == null)
        return null;
      String pkg = resolved.activityInfo.packageName;
      return "android".equals(pkg) ? null : pkg;
    }
    catch (Throwable _e)
    {
      return null;
    }
  }

  private static String applicationLabel(PackageManager pm, String pkg)
  {
    try
    {
      ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
      CharSequence label = pm.getApplicationLabel(ai);
      if (label != null && label.toString().trim().length() > 0)
        return label.toString();
    }
    catch (Throwable _e) {}
    return pkg;
  }

  private static int initialHeightPx(Context ctx, int heightPercent)
  {
    int screenHeight = ctx.getResources().getDisplayMetrics().heightPixels;
    return Math.max(1, Math.round(screenHeight * heightPercent / 100.0f));
  }

  private static boolean openRegularBrowser(Context ctx, String url, String selectedProvider)
  {
    if (ctx == null)
      return false;
    Uri uri = Uri.parse(url);
    if (selectedProvider != null && !BROWSER_SYSTEM_DEFAULT.equals(selectedProvider)
        && startViewIntent(ctx, uri, selectedProvider, null))
      return true;
    return startViewIntent(ctx, uri, null, null);
  }

  private static boolean launchCustomTab(
      Context ctx, String providerPkg, String url, int heightPercent, IBinder sessionBinder)
  {
    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
    intent.setPackage(providerPkg);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
    Bundle session = new Bundle();
    session.putBinder(EXTRA_SESSION, sessionBinder);
    intent.putExtras(session);
    intent.putExtra(EXTRA_TITLE_VISIBILITY, 1);
    intent.putExtra(EXTRA_ENABLE_INSTANT_APPS, true);
    intent.putExtra(EXTRA_INITIAL_ACTIVITY_HEIGHT_PX, initialHeightPx(ctx, heightPercent));
    intent.putExtra(EXTRA_ACTIVITY_HEIGHT_RESIZE_BEHAVIOR, 0);
    return startViewIntent(ctx, intent.getData(), providerPkg, intent);
  }

  private static boolean startViewIntent(
      Context ctx, Uri uri, String pkg, Intent preparedIntent)
  {
    Intent intent = (preparedIntent != null) ? preparedIntent : new Intent(Intent.ACTION_VIEW, uri);
    if (preparedIntent == null)
    {
      intent.addCategory(Intent.CATEGORY_BROWSABLE);
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      if (pkg != null)
        intent.setPackage(pkg);
    }
    try
    {
      ctx.startActivity(intent);
      return true;
    }
    catch (Throwable _e)
    {
      return false;
    }
  }

  private static boolean transactWarmup(IBinder service)
  {
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try
    {
      data.writeInterfaceToken(SERVICE_DESCRIPTOR);
      data.writeLong(0L);
      if (!service.transact(TRANSACTION_WARMUP, data, reply, 0))
        return false;
      reply.readException();
      return reply.readInt() != 0;
    }
    catch (Throwable _e)
    {
      return false;
    }
    finally
    {
      reply.recycle();
      data.recycle();
    }
  }

  private static boolean transactNewSession(IBinder service, IBinder callback)
  {
    Parcel data = Parcel.obtain();
    Parcel reply = Parcel.obtain();
    try
    {
      data.writeInterfaceToken(SERVICE_DESCRIPTOR);
      data.writeStrongBinder(callback);
      if (!service.transact(TRANSACTION_NEW_SESSION, data, reply, 0))
        return false;
      reply.readException();
      return reply.readInt() != 0;
    }
    catch (Throwable _e)
    {
      return false;
    }
    finally
    {
      reply.recycle();
      data.recycle();
    }
  }

  private static final class OneShotLaunch implements ServiceConnection
  {
    private final Context _ctx;
    private final String _providerPkg;
    private final String _url;
    private final int _heightPercent;
    private final String _fallbackBrowser;
    private final Handler _handler = new Handler(Looper.getMainLooper());
    private final Runnable _timeout = new Runnable() {
      @Override public void run() { fallback(); }
    };
    private final IBinder _sessionCallback = new SessionCallbackBinder();
    private boolean _bound;
    private boolean _finished;

    OneShotLaunch(Context ctx, String providerPkg, String url, int heightPercent, String fallbackBrowser)
    {
      _ctx = ctx;
      _providerPkg = providerPkg;
      _url = url;
      _heightPercent = heightPercent;
      _fallbackBrowser = fallbackBrowser;
    }

    boolean bind()
    {
      try
      {
        if (_providerPkg == null)
          return false;
        Intent serviceIntent = new Intent(CUSTOM_TABS_SERVICE_ACTION);
        serviceIntent.setPackage(_providerPkg);
        _bound = _ctx.bindService(serviceIntent, this, Context.BIND_AUTO_CREATE);
        if (!_bound)
          return false;
        if (!_handler.postDelayed(_timeout, CONNECTION_TIMEOUT_MS))
        {
          complete();
          return false;
        }
        return true;
      }
      catch (Throwable _e)
      {
        complete();
        return false;
      }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service)
    {
      try
      {
        if (isFinished())
          return;
        transactWarmup(service);
        if (!transactNewSession(service, _sessionCallback)
            || !launchCustomTab(_ctx, _providerPkg, _url, _heightPercent, _sessionCallback))
        {
          fallback();
          return;
        }
        complete();
      }
      catch (Throwable _e)
      {
        fallback();
      }
    }

    @Override
    public void onServiceDisconnected(ComponentName name)
    {
      fallback();
    }

    private void fallback()
    {
      if (!complete())
        return;
      openRegularBrowser(_ctx, _url, _fallbackBrowser);
    }

    private synchronized boolean isFinished()
    {
      return _finished;
    }

    private boolean complete()
    {
      boolean shouldUnbind;
      synchronized (this)
      {
        if (_finished)
          return false;
        _finished = true;
        shouldUnbind = _bound;
        _bound = false;
      }
      _handler.removeCallbacks(_timeout);
      if (shouldUnbind)
      {
        try { _ctx.unbindService(this); } catch (Throwable _e) {}
      }
      return true;
    }
  }

  private static final class SessionCallbackBinder extends Binder
  {
    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
        throws RemoteException
    {
      if (code == INTERFACE_TRANSACTION)
      {
        if (reply != null)
          reply.writeString(CALLBACK_DESCRIPTOR);
        return true;
      }
      if (code == CALLBACK_GET_INTERFACE_VERSION)
      {
        if (reply != null)
        {
          reply.writeNoException();
          reply.writeInt(CALLBACK_INTERFACE_VERSION);
        }
        return true;
      }
      if (code >= 2 && code <= 12)
      {
        data.enforceInterface(CALLBACK_DESCRIPTOR);
        if (reply != null)
        {
          reply.writeNoException();
          if (code == CALLBACK_EXTRA_WITH_RESULT)
            reply.writeInt(0);
        }
        return true;
      }
      return super.onTransact(code, data, reply, flags);
    }
  }
}
