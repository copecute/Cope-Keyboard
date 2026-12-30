package com.copecute.keyboard;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Transparent helper activity that requests RECORD_AUDIO (and BLUETOOTH_CONNECT on API 31+)
 * when the user taps the Rambler voice mic before microphone permission is granted.
 */
public class VoicePermissionActivity extends Activity
{
  private static final int REQ_CODE = 501;

  @Override
  protected void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    if (Build.VERSION.SDK_INT < 23)
    {
      finish();
      return;
    }
    java.util.ArrayList<String> perms = new java.util.ArrayList<String>();
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
      perms.add(Manifest.permission.RECORD_AUDIO);
    if (Build.VERSION.SDK_INT >= 31
        && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
      perms.add(Manifest.permission.BLUETOOTH_CONNECT);

    if (perms.isEmpty())
    {
      finish();
      return;
    }
    requestPermissions(perms.toArray(new String[0]), REQ_CODE);
  }

  @Override
  public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults)
  {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    if (Build.VERSION.SDK_INT >= 23
        && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
    {
      Toast.makeText(this, R.string.voice_permission_needed, Toast.LENGTH_SHORT).show();
    }
    finish();
  }
}
