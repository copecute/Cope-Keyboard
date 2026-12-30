package com.copecute.keyboard;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages Google ML Kit on-device Translation & Language Identification:
 * - Caches [Translator] instances by (source -> target) pair
 * - Supports "auto" source language detection via ML Kit Language ID
 * - Checks, downloads, and deletes offline models via [RemoteModelManager]
 * - Provides [OnlineFallbackHook] for languages outside ML Kit offline coverage
 */
public final class KeyboardTranslatorManager
{
  public static final String LANG_AUTO = "auto";

  public interface TranslateCallback
  {
    void onDownloadingModel();
    void onSuccess(String translatedText, String resolvedSourceLang);
    void onError(String errorMessage);
  }

  public interface ModelStatusCallback
  {
    void onResult(boolean downloaded);
  }

  /**
   * Optional hook for translating language pairs outside ML Kit's offline models.
   * Keep API keys/backends out of the client; attach a user-configured endpoint if needed.
   */
  public interface OnlineFallbackHook
  {
    void translate(String text, String sourceLang, String targetLang, TranslateCallback callback);
  }

  public static final class LanguageOption
  {
    public final String code;
    public final String displayName;

    public LanguageOption(String code, String displayName)
    {
      this.code = code;
      this.displayName = displayName;
    }
  }

  private final Context _ctx;
  private final Handler _mainHandler = new Handler(Looper.getMainLooper());
  private final Map<String, Translator> _translatorCache = new HashMap<String, Translator>();
  private final AtomicInteger _requestSeq = new AtomicInteger(0);
  private LanguageIdentifier _langIdentifier;
  private OnlineFallbackHook _onlineFallback;

  public KeyboardTranslatorManager(Context ctx)
  {
    _ctx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
  }

  public void setOnlineFallbackHook(OnlineFallbackHook hook)
  {
    _onlineFallback = hook;
  }

  public int nextRequestSeq()
  {
    return _requestSeq.incrementAndGet();
  }

  public void cancelPending()
  {
    _requestSeq.incrementAndGet();
  }

  public static List<LanguageOption> getSupportedLanguages(Context ctx, boolean includeAuto)
  {
    List<LanguageOption> list = new ArrayList<LanguageOption>();
    Locale uiLocale = ctx.getResources().getConfiguration().locale;
    if (uiLocale == null)
      uiLocale = Locale.getDefault();

    for (String mlCode : TranslateLanguage.getAllLanguages())
    {
      Locale loc = Locale.forLanguageTag(mlCode);
      String name = loc.getDisplayLanguage(uiLocale);
      if (name == null || name.isEmpty())
        name = mlCode;
      else
        name = name.substring(0, 1).toUpperCase(uiLocale) + name.substring(1);
      list.add(new LanguageOption(mlCode, name));
    }

    final Locale sortLoc = uiLocale;
    Collections.sort(list, new Comparator<LanguageOption>() {
      @Override
      public int compare(LanguageOption a, LanguageOption b)
      {
        return a.displayName.compareToIgnoreCase(b.displayName);
      }
    });

    if (includeAuto)
      list.add(0, new LanguageOption(LANG_AUTO, ctx.getString(R.string.translate_auto_detect)));
    return list;
  }

  public static String getDisplayName(Context ctx, String code)
  {
    if (LANG_AUTO.equals(code))
      return ctx.getString(R.string.translate_auto_detect);
    Locale uiLocale = ctx.getResources().getConfiguration().locale;
    if (uiLocale == null)
      uiLocale = Locale.getDefault();
    Locale loc = Locale.forLanguageTag(code);
    String name = loc.getDisplayLanguage(uiLocale);
    if (name == null || name.isEmpty())
      return code;
    return name.substring(0, 1).toUpperCase(uiLocale) + name.substring(1);
  }

  public void isModelDownloaded(String langCode, final ModelStatusCallback cb)
  {
    String ml = TranslateLanguage.fromLanguageTag(langCode);
    if (ml == null)
    {
      if (cb != null) cb.onResult(false);
      return;
    }
    TranslateRemoteModel model = new TranslateRemoteModel.Builder(ml).build();
    RemoteModelManager.getInstance().isModelDownloaded(model)
        .addOnSuccessListener(new OnSuccessListener<Boolean>() {
          @Override
          public void onSuccess(Boolean downloaded)
          {
            if (cb != null) cb.onResult(Boolean.TRUE.equals(downloaded));
          }
        })
        .addOnFailureListener(new OnFailureListener() {
          @Override
          public void onFailure(Exception e)
          {
            if (cb != null) cb.onResult(false);
          }
        });
  }

  public void deleteModel(String langCode, final Runnable onComplete)
  {
    String ml = TranslateLanguage.fromLanguageTag(langCode);
    if (ml == null)
    {
      if (onComplete != null) onComplete.run();
      return;
    }
    TranslateRemoteModel model = new TranslateRemoteModel.Builder(ml).build();
    RemoteModelManager.getInstance().deleteDownloadedModel(model)
        .addOnSuccessListener(new OnSuccessListener<Void>() {
          @Override public void onSuccess(Void unused)
          {
            if (onComplete != null) onComplete.run();
          }
        })
        .addOnFailureListener(new OnFailureListener() {
          @Override public void onFailure(Exception e)
          {
            if (onComplete != null) onComplete.run();
          }
        });
  }

  public void translate(
      final String text,
      final String sourceCode,
      final String targetCode,
      final String fallbackSourceCode,
      final TranslateCallback callback)
  {
    final int seq = nextRequestSeq();
    if (TextUtils.isEmpty(text))
    {
      if (callback != null)
        callback.onSuccess("", sourceCode);
      return;
    }

    if (LANG_AUTO.equals(sourceCode))
    {
      getLanguageIdentifier().identifyLanguage(text)
          .addOnSuccessListener(new OnSuccessListener<String>() {
            @Override
            public void onSuccess(String detected)
            {
              if (seq != _requestSeq.get())
                return;
              String resolved = TranslateLanguage.fromLanguageTag(detected);
              if (resolved == null || "und".equals(detected))
                resolved = TranslateLanguage.fromLanguageTag(fallbackSourceCode);
              if (resolved == null)
                resolved = TranslateLanguage.VIETNAMESE;
              if (resolved.equals(targetCode))
                resolved = TranslateLanguage.ENGLISH.equals(targetCode)
                    ? TranslateLanguage.VIETNAMESE : TranslateLanguage.ENGLISH;
              runTranslation(seq, text, resolved, targetCode, callback);
            }
          })
          .addOnFailureListener(new OnFailureListener() {
            @Override
            public void onFailure(Exception e)
            {
              if (seq != _requestSeq.get())
                return;
              String resolved = TranslateLanguage.fromLanguageTag(fallbackSourceCode);
              if (resolved == null)
                resolved = TranslateLanguage.VIETNAMESE;
              runTranslation(seq, text, resolved, targetCode, callback);
            }
          });
    }
    else
    {
      runTranslation(seq, text, sourceCode, targetCode, callback);
    }
  }

  private void runTranslation(
      final int seq,
      final String text,
      final String sourceCode,
      final String targetCode,
      final TranslateCallback callback)
  {
    final String srcMl = TranslateLanguage.fromLanguageTag(sourceCode);
    final String dstMl = TranslateLanguage.fromLanguageTag(targetCode);
    if (srcMl == null || dstMl == null)
    {
      if (_onlineFallback != null)
      {
        _onlineFallback.translate(text, sourceCode, targetCode, callback);
      }
      else if (callback != null)
      {
        callback.onError(_ctx.getString(R.string.translate_error_unsupported));
      }
      return;
    }

    if (srcMl.equals(dstMl))
    {
      if (callback != null)
        callback.onSuccess(text, srcMl);
      return;
    }

    final Translator translator = getOrCreateTranslator(srcMl, dstMl);
    TranslateRemoteModel srcModel = new TranslateRemoteModel.Builder(srcMl).build();
    TranslateRemoteModel dstModel = new TranslateRemoteModel.Builder(dstMl).build();

    RemoteModelManager rmm = RemoteModelManager.getInstance();
    rmm.isModelDownloaded(srcModel).addOnSuccessListener(new OnSuccessListener<Boolean>() {
      @Override
      public void onSuccess(final Boolean hasSrc)
      {
        if (seq != _requestSeq.get()) return;
        rmm.isModelDownloaded(dstModel).addOnSuccessListener(new OnSuccessListener<Boolean>() {
          @Override
          public void onSuccess(Boolean hasDst)
          {
            if (seq != _requestSeq.get()) return;
            if (!Boolean.TRUE.equals(hasSrc) || !Boolean.TRUE.equals(hasDst))
            {
              if (callback != null)
                callback.onDownloadingModel();
            }
            DownloadConditions conditions = new DownloadConditions.Builder().build();
            translator.downloadModelIfNeeded(conditions)
                .addOnSuccessListener(new OnSuccessListener<Void>() {
                  @Override
                  public void onSuccess(Void unused)
                  {
                    if (seq != _requestSeq.get()) return;
                    translator.translate(text)
                        .addOnSuccessListener(new OnSuccessListener<String>() {
                          @Override
                          public void onSuccess(String result)
                          {
                            if (seq == _requestSeq.get() && callback != null)
                              callback.onSuccess(result, srcMl);
                          }
                        })
                        .addOnFailureListener(new OnFailureListener() {
                          @Override
                          public void onFailure(Exception e)
                          {
                            if (seq == _requestSeq.get() && callback != null)
                              callback.onError(_ctx.getString(R.string.translate_error_network));
                          }
                        });
                  }
                })
                .addOnFailureListener(new OnFailureListener() {
                  @Override
                  public void onFailure(Exception e)
                  {
                    if (seq == _requestSeq.get() && callback != null)
                      callback.onError(_ctx.getString(R.string.translate_error_network));
                  }
                });
          }
        });
      }
    });
  }

  private synchronized Translator getOrCreateTranslator(String srcMl, String dstMl)
  {
    String key = srcMl + "->" + dstMl;
    Translator t = _translatorCache.get(key);
    if (t == null)
    {
      TranslatorOptions opts = new TranslatorOptions.Builder()
          .setSourceLanguage(srcMl)
          .setTargetLanguage(dstMl)
          .build();
      t = Translation.getClient(opts);
      _translatorCache.put(key, t);
    }
    return t;
  }

  private synchronized LanguageIdentifier getLanguageIdentifier()
  {
    if (_langIdentifier == null)
      _langIdentifier = LanguageIdentification.getClient();
    return _langIdentifier;
  }

  public synchronized void closeAll()
  {
    cancelPending();
    for (Translator t : _translatorCache.values())
    {
      try { t.close(); } catch (Throwable _e) {}
    }
    _translatorCache.clear();
    if (_langIdentifier != null)
    {
      try { _langIdentifier.close(); } catch (Throwable _e) {}
      _langIdentifier = null;
    }
  }
}
