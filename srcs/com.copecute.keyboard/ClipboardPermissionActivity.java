package com.copecute.keyboard;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/**
 * Translucent helper activity to request storage/media permission for
 * capturing screenshots into the clipboard history.
 */
public class ClipboardPermissionActivity extends Activity
{
  private static final int REQ_MEDIA_IMAGES = 2002;

  public static String requiredPermission()
  {
    return (Build.VERSION.SDK_INT >= 33)
        ? Manifest.permission.READ_MEDIA_IMAGES
        : Manifest.permission.READ_EXTERNAL_STORAGE;
  }

  public static boolean hasPermission(Context ctx)
  {
    if (ctx == null)
      return false;
    return ContextCompat.checkSelfPermission(ctx, requiredPermission())
        == PackageManager.PERMISSION_GRANTED;
  }

  @Override
  protected void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    if (hasPermission(this))
    {
      ClipboardHistoryService svc = ClipboardHistoryService.get_service(this);
      if (svc != null)
        svc.onMediaPermissionGranted();
      finish();
      return;
    }
    ActivityCompat.requestPermissions(this, new String[]{ requiredPermission() }, REQ_MEDIA_IMAGES);
  }

  @Override
  public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults)
  {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    if (requestCode == REQ_MEDIA_IMAGES
        && grantResults.length > 0
        && grantResults[0] == PackageManager.PERMISSION_GRANTED)
    {
      ClipboardHistoryService svc = ClipboardHistoryService.get_service(this);
      if (svc != null)
        svc.onMediaPermissionGranted();
    }
    finish();
  }
}
