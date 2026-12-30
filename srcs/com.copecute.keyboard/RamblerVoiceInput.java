package com.copecute.keyboard;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.TextUtils;
import android.view.inputmethod.InputConnection;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Rambler-style streaming voice typing engine with:
 * - Partial streaming recognition directly into InputConnection
 * - Silence auto-stop timer reset on speech RMS level (Rambler behavior)
 * - Optional Bluetooth SCO microphone routing toggle
 */
public final class RamblerVoiceInput
{
  public interface Listener
  {
    void onVoiceStateChanged(boolean listening, String statusText, float level01);
    void onVoiceEnded();
  }

  private static final float SPEECH_RMS_THRESHOLD = 2.5f;

  private final Context _ctx;
  private final Listener _listener;
  private final Handler _handler = new Handler(Looper.getMainLooper());

  private SpeechRecognizer _recognizer;
  private InputConnection _activeConn;
  private boolean _isListening = false;
  private boolean _bluetoothScoActive = false;
  private String _lastPartial = "";

  private final Runnable _autoStopRunnable = new Runnable() {
    @Override
    public void run()
    {
      stop();
    }
  };

  public RamblerVoiceInput(Context ctx, Listener listener)
  {
    _ctx = ctx;
    _listener = listener;
  }

  public static boolean hasMicPermission(Context ctx)
  {
    if (Build.VERSION.SDK_INT < 23)
      return true;
    return ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        == PackageManager.PERMISSION_GRANTED;
  }

  public static boolean isBluetoothMicEnabled(Context ctx)
  {
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
    return prefs.getBoolean("voice_bluetooth_mic", false);
  }

  public static void setBluetoothMicEnabled(Context ctx, boolean enabled)
  {
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
    prefs.edit().putBoolean("voice_bluetooth_mic", enabled).apply();
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(ctx, prefs);
  }

  public boolean isListening()
  {
    return _isListening;
  }

  public boolean start(InputConnection conn)
  {
    if (!hasMicPermission(_ctx))
    {
      Intent i = new Intent(_ctx, VoicePermissionActivity.class);
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      _ctx.startActivity(i);
      return false;
    }
    if (!SpeechRecognizer.isRecognitionAvailable(_ctx))
      return false;

    stopInternal(false);
    _activeConn = conn;
    _lastPartial = "";

    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(_ctx);
    boolean useBt = prefs.getBoolean("voice_bluetooth_mic", false);
    if (useBt)
      startBluetoothScoIfPossible();

    _recognizer = SpeechRecognizer.createSpeechRecognizer(_ctx);
    _recognizer.setRecognitionListener(new RecognitionListener() {
      @Override
      public void onReadyForSpeech(Bundle params)
      {
        _isListening = true;
        resetAutoStopTimer();
        notifyState(true, _ctx.getString(R.string.voice_status_listening), 0.1f);
      }

      @Override
      public void onBeginningOfSpeech()
      {
        resetAutoStopTimer();
      }

      @Override
      public void onRmsChanged(float rmsdB)
      {
        float norm = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 12f));
        if (rmsdB >= SPEECH_RMS_THRESHOLD)
          resetAutoStopTimer();
        if (_isListening)
          notifyState(true, _ctx.getString(R.string.voice_status_listening), norm);
      }

      @Override public void onBufferReceived(byte[] buffer) {}

      @Override
      public void onEndOfSpeech()
      {
        cancelAutoStopTimer();
      }

      @Override
      public void onError(int error)
      {
        commitPendingPartial();
        stopInternal(false);
        notifyState(false, _ctx.getString(R.string.voice_status_stopped), 0f);
      }

      @Override
      public void onResults(Bundle results)
      {
        ArrayList<String> matches = results != null
            ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
        if (matches != null && !matches.isEmpty() && !TextUtils.isEmpty(matches.get(0)))
        {
          commitFinalText(matches.get(0));
        }
        else
        {
          commitPendingPartial();
        }
        stopInternal(true);
      }

      @Override
      public void onPartialResults(Bundle partialResults)
      {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(_ctx);
        if (!p.getBoolean("voice_partial_results", true))
          return;
        ArrayList<String> matches = partialResults != null
            ? partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
        if (matches != null && !matches.isEmpty())
        {
          String text = matches.get(0);
          if (text != null && !text.equals(_lastPartial))
          {
            _lastPartial = text;
            if (_activeConn != null)
              _activeConn.setComposingText(text, 1);
            resetAutoStopTimer();
          }
        }
      }

      @Override public void onEvent(int eventType, Bundle params) {}
    });

    Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
    intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, prefs.getBoolean("voice_partial_results", true));
    intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, _ctx.getPackageName());

    String lang = resolveVoiceLanguage(prefs);
    if (lang != null)
      intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);

    int autoStopSec = readAutoStopSeconds(prefs);
    if (autoStopSec > 0)
      intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, autoStopSec * 1000L);

    _isListening = true;
    notifyState(true, _ctx.getString(R.string.voice_status_initializing), 0.05f);
    _recognizer.startListening(intent);
    resetAutoStopTimer();
    return true;
  }

  public void stop()
  {
    commitPendingPartial();
    stopInternal(true);
  }

  public void destroy()
  {
    stopInternal(false);
  }

  private void stopInternal(boolean notifyEnded)
  {
    cancelAutoStopTimer();
    _isListening = false;
    if (_recognizer != null)
    {
      try
      {
        _recognizer.stopListening();
        _recognizer.destroy();
      }
      catch (Throwable _e) {}
      _recognizer = null;
    }
    stopBluetoothSco();
    notifyState(false, _ctx.getString(R.string.voice_status_stopped), 0f);
    if (notifyEnded && _listener != null)
      _listener.onVoiceEnded();
  }

  private void commitFinalText(String text)
  {
    _lastPartial = "";
    if (_activeConn == null || TextUtils.isEmpty(text))
      return;
    _activeConn.commitText(text + " ", 1);
  }

  private void commitPendingPartial()
  {
    if (_activeConn != null && !TextUtils.isEmpty(_lastPartial))
    {
      _activeConn.commitText(_lastPartial + " ", 1);
    }
    _lastPartial = "";
  }

  private void resetAutoStopTimer()
  {
    cancelAutoStopTimer();
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(_ctx);
    int sec = readAutoStopSeconds(prefs);
    if (sec > 0)
      _handler.postDelayed(_autoStopRunnable, sec * 1000L);
  }

  private void cancelAutoStopTimer()
  {
    _handler.removeCallbacks(_autoStopRunnable);
  }

  private int readAutoStopSeconds(SharedPreferences prefs)
  {
    try
    {
      return Math.max(0, prefs.getInt("voice_auto_stop_seconds", 5));
    }
    catch (ClassCastException _e)
    {
      try { return Math.max(0, Integer.parseInt(prefs.getString("voice_auto_stop_seconds", "5"))); }
      catch (Exception _e2) { return 5; }
    }
  }

  private String resolveVoiceLanguage(SharedPreferences prefs)
  {
    String lang = prefs.getString("voice_language", "auto");
    if (lang != null && !"auto".equals(lang) && !lang.isEmpty())
      return lang.replace('_', '-');
    Locale def = Locale.getDefault();
    return (def != null) ? def.toLanguageTag() : "vi-VN";
  }

  private void startBluetoothScoIfPossible()
  {
    try
    {
      AudioManager am = (AudioManager)_ctx.getSystemService(Context.AUDIO_SERVICE);
      if (am != null && am.isBluetoothScoAvailableOffCall())
      {
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        am.startBluetoothSco();
        am.setBluetoothScoOn(true);
        _bluetoothScoActive = true;
      }
    }
    catch (Throwable _e) {}
  }

  private void stopBluetoothSco()
  {
    if (!_bluetoothScoActive)
      return;
    _bluetoothScoActive = false;
    try
    {
      AudioManager am = (AudioManager)_ctx.getSystemService(Context.AUDIO_SERVICE);
      if (am != null)
      {
        am.setBluetoothScoOn(false);
        am.stopBluetoothSco();
        am.setMode(AudioManager.MODE_NORMAL);
      }
    }
    catch (Throwable _e) {}
  }

  private void notifyState(boolean listening, String status, float level01)
  {
    if (_listener != null)
      _listener.onVoiceStateChanged(listening, status, level01);
  }
}
