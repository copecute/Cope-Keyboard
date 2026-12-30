package com.copecute.keyboard.suggestions;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import juloo.cdict.Cdict;
import com.copecute.keyboard.Config;
import com.copecute.keyboard.ComposeKey;
import com.copecute.keyboard.ComposeKeyData;
import com.copecute.keyboard.KeyboardData;
import com.copecute.keyboard.VietnameseInputEngine;

/**
 * Hybrid smart word predictor combining:
 * - AOSP Cdict (.dict) with frequency & spatial keyboard-coordinate Damerau-Levenshtein
 * - Personalized SQLite unigrams & bigrams with time-decay and negative feedback
 * - In-memory LRU cache + cancellable async background query execution
 */
public final class Suggestions
{
  Callback _callback;
  Config _config;
  boolean _enabled;
  UserDictionaryDb _userDb;
  Map<Character, float[]> _keyCoords;
  String _prevWord = "";
  boolean _isVietnameseLayout = false;

  private final LruCache<String, CachedResult> _cache = new LruCache<String, CachedResult>(128);
  private final ExecutorService _executor = Executors.newSingleThreadExecutor();
  private final Handler _mainHandler = new Handler(Looper.getMainLooper());
  private final AtomicInteger _querySeq = new AtomicInteger(0);

  /** Current suggestions. The best suggestion is at index [0] (center slot). */
  public String[] suggestions = new String[MAX_COUNT];
  /** Number of suggestions at the beginning of [suggestions] that are non-null. */
  public int count = 0;
  public String emoji_suggestion = null;
  /** Number of suggestions in [suggestions]. */
  public static final int MAX_COUNT = 3;

  private static final class CachedResult
  {
    final String[] items;
    final int count;
    final String emoji;

    CachedResult(String[] items, int count, String emoji)
    {
      this.items = items;
      this.count = count;
      this.emoji = emoji;
    }
  }

  private static final class RankedCandidate
  {
    final String word;
    final double score;

    RankedCandidate(String word, double score)
    {
      this.word = word;
      this.score = score;
    }
  }

  public Suggestions(Callback c, Config conf)
  {
    _callback = c;
    _config = conf;
  }

  public void setUserDictionary(Context ctx)
  {
    if (ctx != null)
    {
      _userDb = UserDictionaryDb.instance(ctx);
      if (_userDb != null)
      {
        _executor.execute(new Runnable() {
          @Override
          public void run()
          {
            _userDb.pruneExpiredIfNeeded(System.currentTimeMillis());
          }
        });
      }
    }
  }

  public void updateLayout(KeyboardData layout)
  {
    _keyCoords = KeyboardTypoScorer.extractKeyCoordinates(layout);
    _isVietnameseLayout = (layout != null && layout.vietnamese);
    _cache.evictAll();
  }

  public void setPreviousWord(String prevWord)
  {
    _prevWord = (prevWord == null) ? "" : prevWord.trim();
  }

  public String getPreviousWord()
  {
    return _prevWord;
  }

  public void undoRecordedWord(final String prevWord, final String word)
  {
    if (_userDb == null || word == null || word.trim().isEmpty())
      return;
    final String clean = word.trim();
    _cache.evictAll();
    _executor.execute(new Runnable() {
      @Override
      public void run()
      {
        _userDb.undoRecordedWord(prevWord, clean);
      }
    });
  }

  public void recordCommittedWord(String word)
  {
    if (_userDb != null && word != null && !word.trim().isEmpty())
    {
      final String clean = word.trim();
      final String prev = _prevWord;
      _cache.evictAll();
      _executor.execute(new Runnable() {
        @Override
        public void run()
        {
          _userDb.recordWord(clean);
          if (!prev.isEmpty())
            _userDb.recordBigram(prev, clean);
        }
      });
    }
  }

  public void applyNegativeFeedback(final String originalWord, final String correctedWord)
  {
    if (_userDb == null)
      return;
    _cache.evictAll();
    _executor.execute(new Runnable() {
      @Override
      public void run()
      {
        _userDb.applyNegativeFeedback(originalWord, correctedWord);
      }
    });
  }

  public void started()
  {
    _enabled = _config.editor_config.should_show_candidates_view;
    _prevWord = "";
    _querySeq.incrementAndGet();
    clear();
  }

  public void currently_typed_word(final String word)
  {
    if (!_enabled)
      return;
    final int seq = _querySeq.incrementAndGet();
    final String safeWord = (word == null) ? "" : word;
    final String prev = _prevWord;

    if (safeWord.isEmpty())
    {
      if (prev.isEmpty() || _userDb == null)
      {
        clear();
        _callback.set_suggestions(this);
        return;
      }
      final String cacheKey = buildCacheKey("", prev);
      CachedResult hit = _cache.get(cacheKey);
      if (hit != null)
      {
        applyCached(hit);
        _callback.set_suggestions(this);
        return;
      }
      _executor.execute(new Runnable() {
        @Override
        public void run()
        {
          final CachedResult res = computeNextWordSuggestions(prev);
          _cache.put(cacheKey, res);
          _mainHandler.post(new Runnable() {
            @Override
            public void run()
            {
              if (seq == _querySeq.get())
              {
                applyCached(res);
                _callback.set_suggestions(Suggestions.this);
              }
            }
          });
        }
      });
      return;
    }

    if (_config.current_dictionary == null && _userDb == null)
    {
      clear();
      _callback.set_suggestions(this);
      return;
    }

    final String cacheKey = buildCacheKey(safeWord, prev);
    CachedResult hit = _cache.get(cacheKey);
    if (hit != null)
    {
      applyCached(hit);
      _callback.set_suggestions(this);
      return;
    }

    _executor.execute(new Runnable() {
      @Override
      public void run()
      {
        final CachedResult res = computeSuggestions(safeWord, prev);
        _cache.put(cacheKey, res);
        _mainHandler.post(new Runnable() {
          @Override
          public void run()
          {
            if (seq == _querySeq.get())
            {
              applyCached(res);
              _callback.set_suggestions(Suggestions.this);
            }
          }
        });
      }
    });
  }

  private String buildCacheKey(String word, String prev)
  {
    String dictName = (_config.current_dictionary_name != null) ? _config.current_dictionary_name : "";
    return dictName + "|" + (_isVietnameseLayout ? "1" : "0") + "|" + prev + "|" + word;
  }

  private void applyCached(CachedResult res)
  {
    count = res.count;
    for (int i = 0; i < MAX_COUNT; i++)
      suggestions[i] = res.items[i];
    emoji_suggestion = res.emoji;
  }

  void clear()
  {
    count = 0;
    for (int i = 0; i < MAX_COUNT; i++)
      suggestions[i] = null;
    emoji_suggestion = null;
  }

  int query_suggestions(String word)
  {
    CachedResult res = computeSuggestions(word, _prevWord);
    applyCached(res);
    return count;
  }

  private CachedResult computeNextWordSuggestions(String prev)
  {
    String[] out = new String[MAX_COUNT];
    int i = 0;
    if (_userDb != null)
    {
      List<UserDictionaryDb.ScoredWord> nexts = _userDb.queryNextWordBigrams(prev, MAX_COUNT);
      Set<String> seen = new HashSet<String>();
      for (UserDictionaryDb.ScoredWord sw : nexts)
      {
        if (i >= MAX_COUNT)
          break;
        String k = sw.token.toLowerCase(Locale.ROOT);
        if (seen.add(k))
          out[i++] = sw.token;
      }
    }
    return new CachedResult(out, i, null);
  }

  private CachedResult computeSuggestions(String word, String prev)
  {
    Cdict dict = _config.current_dictionary;
    boolean first_char_upper = Character.isUpperCase(word.charAt(0));
    String normalized = apply_substitutions(word);

    List<RankedCandidate> pool = new ArrayList<RankedCandidate>();
    Set<String> seenLower = new HashSet<String>();
    Map<String, Double> bigramBoosts = (_userDb != null && !prev.isEmpty())
        ? _userDb.queryBigramBoosts(prev) : Collections.<String, Double>emptyMap();

    // 1. Personalized user dictionary (SQLite user_words + time-decay + bigram + penalty)
    if (_userDb != null)
    {
      List<UserDictionaryDb.ScoredWord> userMatches =
          _userDb.queryMatches(word, prev, _keyCoords, 6);
      for (UserDictionaryDb.ScoredWord sw : userMatches)
      {
        String key = sw.token.toLowerCase(Locale.ROOT);
        if (seenLower.add(key))
          pool.add(new RankedCandidate(sw.token, sw.score));
      }
    }

    // 2. Built-in AOSP Cdict with frequency, bigram boost, and spatial Damerau-Levenshtein
    if (dict != null)
    {
      Cdict.Result r = dict.find(normalized);
      if (r.found)
      {
        String w = dict.word(r.index);
        String key = w.toLowerCase(Locale.ROOT);
        if (seenLower.add(key))
        {
          double bg = bigramBoosts.containsKey(key) ? bigramBoosts.get(key) : 0.0;
          pool.add(new RankedCandidate(w, -0.03 * dict.freq(r.index) - bg));
        }
      }
      int[] suffixes = dict.suffixes(r, 8);
      for (int idx : suffixes)
      {
        String w = dict.word(idx);
        String key = w.toLowerCase(Locale.ROOT);
        if (seenLower.add(key))
        {
          double bg = bigramBoosts.containsKey(key) ? bigramBoosts.get(key) : 0.0;
          double s = 0.15 + 0.02 * Math.max(0, w.length() - normalized.length())
              - 0.02 * dict.freq(idx) - bg;
          pool.add(new RankedCandidate(w, s));
        }
      }
      // Spatial proximity typo correction: skip if user is actively composing a Telex/VNI syllable
      // that already has an exact dictionary match or ends in a Vietnamese diacritic key.
      boolean allowTypo = normalized.length() >= 3 && !shouldDeferTypoForVietnamese(word, r.found);
      if (allowTypo)
      {
        int[] dist = dict.distance(normalized, 1, 20);
        for (int idx : dist)
        {
          String w = dict.word(idx);
          String key = w.toLowerCase(Locale.ROOT);
          if (seenLower.add(key))
          {
            double editCost = KeyboardTypoScorer.damerauLevenshtein(
                normalized, w, _keyCoords);
            double bg = bigramBoosts.containsKey(key) ? bigramBoosts.get(key) : 0.0;
            double s = editCost - 0.025 * dict.freq(idx) - bg;
            pool.add(new RankedCandidate(w, s));
          }
        }
      }
    }

    Collections.sort(pool, new Comparator<RankedCandidate>() {
      @Override
      public int compare(RankedCandidate a, RankedCandidate b)
      {
        return Double.compare(a.score, b.score);
      }
    });

    String[] out = new String[MAX_COUNT];
    int i = 0;
    for (RankedCandidate rc : pool)
    {
      if (i >= MAX_COUNT)
        break;
      out[i++] = rc.word;
    }
    if (first_char_upper)
      capitalize_results(out, i);
    String emoji = query_emoji(normalized);
    return new CachedResult(out, i, emoji);
  }

  private boolean shouldDeferTypoForVietnamese(String rawWord, boolean exactFound)
  {
    String modeName = (_config != null) ? _config.vietnameseModeName() : "Off";
    if (!_isVietnameseLayout || "Off".equals(modeName))
      return false;
    if (exactFound)
      return false;
    char last = Character.toLowerCase(rawWord.charAt(rawWord.length() - 1));
    if ("Telex".equals(modeName))
    {
      return last == 'w' || last == 's' || last == 'f' || last == 'r'
          || last == 'x' || last == 'j' || last == 'z';
    }
    return last >= '0' && last <= '9';
  }

  static void capitalize_results(String[] s, int count)
  {
    for (int i = 0; i < count; i++)
      s[i] = s[i].substring(0, 1).toUpperCase() + s[i].substring(1);
  }

  String query_emoji(String word)
  {
    Cdict dict = _config.emoji_dictionary;
    if (dict == null || word.length() < 3)
      return null;
    Cdict.Result r = dict.find(word);
    if (r.found)
      return dict.word(r.index);
    int[] s = dict.suffixes(r, 1);
    if (s.length > 0)
      return dict.word(s[0]);
    return null;
  }

  String apply_substitutions(String w)
  {
    StringBuilder b = new StringBuilder(w);
    int len = w.length();
    for (int i = 0; i < len; i++)
    {
      char r =
        ComposeKey.transform_char(ComposeKeyData.substitutions, b.charAt(i));
      if (r != 0) b.setCharAt(i, r);
    }
    return b.toString();
  }

  public static interface Callback
  {
    public void set_suggestions(Suggestions s);
  }
}
