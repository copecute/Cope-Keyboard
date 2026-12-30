package com.copecute.keyboard.suggestions;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * SQLite-backed personalized user dictionary storing:
 * - `user_words(token, token_lower, count, penalty, last_used)`
 * - `user_bigrams(prev_lower, next_token, next_lower, count, last_used)`
 * Supports time-decay scoring, bigram next-word prediction, and negative
 * feedback.
 */
public final class UserDictionaryDb extends SQLiteOpenHelper {
  private static final String DB_NAME = "cope_user_words.db";
  private static final int DB_VERSION = 3;
  private static final String TABLE_WORDS = "user_words";
  private static final String TABLE_BIGRAMS = "user_bigrams";
  private static final long DAY_MS = 86400000L;
  private static final long LOW_FREQ_TTL_MS = 30L * DAY_MS;
  private static final long HIGH_FREQ_TTL_MS = 60L * DAY_MS;
  private static final int HIGH_FREQ_THRESHOLD = 25;
  private static final long PRUNE_INTERVAL_MS = 12L * 3600L * 1000L;
  private long _lastPruneMs = 0L;

  public static final class ScoredWord {
    public final String token;
    public final int count;
    public final long lastUsed;
    public final double score;

    ScoredWord(String token, int count, long lastUsed, double score) {
      this.token = token;
      this.count = count;
      this.lastUsed = lastUsed;
      this.score = score;
    }
  }

  private static UserDictionaryDb _instance;

  public static synchronized UserDictionaryDb instance(Context ctx) {
    if (_instance == null && ctx != null) {
      Context app = ctx.getApplicationContext();
      _instance = new UserDictionaryDb(app != null ? app : ctx);
    }
    return _instance;
  }

  private UserDictionaryDb(Context context) {
    super(context, DB_NAME, null, DB_VERSION);
  }

  @Override
  public void onCreate(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_WORDS + " ("
        + "token TEXT PRIMARY KEY, "
        + "token_lower TEXT NOT NULL, "
        + "count INTEGER NOT NULL DEFAULT 1, "
        + "penalty INTEGER NOT NULL DEFAULT 0, "
        + "last_used INTEGER NOT NULL)");
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_words_lower ON "
        + TABLE_WORDS + "(token_lower)");
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_words_last_used ON "
        + TABLE_WORDS + "(last_used)");

    db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_BIGRAMS + " ("
        + "prev_lower TEXT NOT NULL, "
        + "next_token TEXT NOT NULL, "
        + "next_lower TEXT NOT NULL, "
        + "count INTEGER NOT NULL DEFAULT 1, "
        + "last_used INTEGER NOT NULL, "
        + "PRIMARY KEY (prev_lower, next_token))");
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_bigrams_prev ON "
        + TABLE_BIGRAMS + "(prev_lower, count DESC, last_used DESC)");
    db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_bigrams_last_used ON "
        + TABLE_BIGRAMS + "(last_used)");
  }

  @Override
  public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    if (oldVersion < 2) {
      try {
        db.execSQL("ALTER TABLE " + TABLE_WORDS
            + " ADD COLUMN penalty INTEGER NOT NULL DEFAULT 0");
      } catch (Throwable _e) {
      }
    }
    onCreate(db);
  }

  private static boolean isValidToken(String token) {
    if (token == null || token.length() < 2 || token.length() > 48)
      return false;
    for (int i = 0; i < token.length(); i++) {
      if (Character.isLetter(token.charAt(i)))
        return true;
    }
    return false;
  }

  public void recordWord(String rawWord) {
    if (rawWord == null)
      return;
    String token = rawWord.trim();
    if (!isValidToken(token))
      return;

    String lower = token.toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    try {
      SQLiteDatabase db = getWritableDatabase();
      int existingCount = 0;
      int existingPenalty = 0;
      Cursor c = db.rawQuery(
          "SELECT count, penalty FROM " + TABLE_WORDS + " WHERE token = ? LIMIT 1",
          new String[] { token });
      try {
        if (c.moveToFirst()) {
          existingCount = c.getInt(0);
          existingPenalty = c.getInt(1);
        }
      } finally {
        c.close();
      }
      ContentValues cv = new ContentValues();
      cv.put("token", token);
      cv.put("token_lower", lower);
      cv.put("count", existingCount + 1);
      cv.put("penalty", Math.max(0, existingPenalty - 1));
      cv.put("last_used", now);
      db.insertWithOnConflict(TABLE_WORDS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
      pruneExpiredIfNeeded(now);
    } catch (Throwable _e) {
    }
  }

  /**
   * Reverts a word (and optional bigram) recorded right before a Space that was
   * immediately deleted with Backspace. Decrements `count` or deletes if `count <= 1`.
   */
  public void undoRecordedWord(String prevRaw, String wordRaw) {
    if (wordRaw == null)
      return;
    String token = wordRaw.trim();
    if (!isValidToken(token))
      return;
    try {
      SQLiteDatabase db = getWritableDatabase();
      Cursor c = db.rawQuery(
          "SELECT count FROM " + TABLE_WORDS + " WHERE token = ? LIMIT 1",
          new String[] { token });
      int cnt = 0;
      try {
        if (c.moveToFirst())
          cnt = c.getInt(0);
      } finally {
        c.close();
      }
      if (cnt > 1) {
        db.execSQL("UPDATE " + TABLE_WORDS + " SET count = count - 1 WHERE token = ?",
            new Object[] { token });
      } else if (cnt == 1) {
        db.delete(TABLE_WORDS, "token = ?", new String[] { token });
      }

      if (prevRaw != null) {
        String prev = prevRaw.trim();
        if (isValidToken(prev)) {
          String prevLower = prev.toLowerCase(Locale.ROOT);
          Cursor bc = db.rawQuery(
              "SELECT count FROM " + TABLE_BIGRAMS
                  + " WHERE prev_lower = ? AND next_token = ? LIMIT 1",
              new String[] { prevLower, token });
          int bcnt = 0;
          try {
            if (bc.moveToFirst())
              bcnt = bc.getInt(0);
          } finally {
            bc.close();
          }
          if (bcnt > 1) {
            db.execSQL("UPDATE " + TABLE_BIGRAMS
                + " SET count = count - 1 WHERE prev_lower = ? AND next_token = ?",
                new Object[] { prevLower, token });
          } else if (bcnt == 1) {
            db.delete(TABLE_BIGRAMS, "prev_lower = ? AND next_token = ?",
                new String[] { prevLower, token });
          }
        }
      }
    } catch (Throwable _e) {
    }
  }

  /**
   * Periodically removes stale entries on the background worker (throttled to
   * once every 12h):
   * - Low-frequency entries (`count < 5`) unused for >= 30 days
   * - High-frequency entries (`count >= 5`) unused for >= 60 days
   */
  public synchronized void pruneExpiredIfNeeded(long nowMs) {
    if (_lastPruneMs > 0L && (nowMs - _lastPruneMs) < PRUNE_INTERVAL_MS)
      return;
    _lastPruneMs = nowMs;
    pruneExpired(nowMs);
  }

  public int pruneExpired(long nowMs) {
    long cutoffLow = nowMs - LOW_FREQ_TTL_MS;
    long cutoffHigh = nowMs - HIGH_FREQ_TTL_MS;
    String where = "(count < ? AND last_used < ?) OR last_used < ?";
    String[] args = new String[] {
        String.valueOf(HIGH_FREQ_THRESHOLD),
        String.valueOf(cutoffLow),
        String.valueOf(cutoffHigh)
    };
    int removed = 0;
    try {
      SQLiteDatabase db = getWritableDatabase();
      removed += db.delete(TABLE_WORDS, where, args);
      removed += db.delete(TABLE_BIGRAMS, where, args);
    } catch (Throwable _e) {
    }
    return removed;
  }

  public void recordBigram(String prevRaw, String nextRaw) {
    if (prevRaw == null || nextRaw == null)
      return;
    String prev = prevRaw.trim();
    String next = nextRaw.trim();
    if (!isValidToken(prev) || !isValidToken(next))
      return;

    String prevLower = prev.toLowerCase(Locale.ROOT);
    String nextLower = next.toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    try {
      SQLiteDatabase db = getWritableDatabase();
      int existingCount = 0;
      Cursor c = db.rawQuery(
          "SELECT count FROM " + TABLE_BIGRAMS
              + " WHERE prev_lower = ? AND next_token = ? LIMIT 1",
          new String[] { prevLower, next });
      try {
        if (c.moveToFirst())
          existingCount = c.getInt(0);
      } finally {
        c.close();
      }
      ContentValues cv = new ContentValues();
      cv.put("prev_lower", prevLower);
      cv.put("next_token", next);
      cv.put("next_lower", nextLower);
      cv.put("count", existingCount + 1);
      cv.put("last_used", now);
      db.insertWithOnConflict(TABLE_BIGRAMS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    } catch (Throwable _e) {
    }
  }

  /**
   * Negative feedback when the user presses Backspace immediately after an
   * auto-correction:
   * penalize [correctedWord] and boost [originalWord].
   */
  public void applyNegativeFeedback(String originalWord, String correctedWord) {
    if (originalWord == null || correctedWord == null)
      return;
    String orig = originalWord.trim();
    String corr = correctedWord.trim();
    long now = System.currentTimeMillis();
    try {
      SQLiteDatabase db = getWritableDatabase();
      if (isValidToken(corr)) {
        int cnt = 1;
        int pen = 0;
        Cursor c = db.rawQuery(
            "SELECT count, penalty FROM " + TABLE_WORDS + " WHERE token = ? LIMIT 1",
            new String[] { corr });
        try {
          if (c.moveToFirst()) {
            cnt = Math.max(1, c.getInt(0) - 1);
            pen = c.getInt(1);
          }
        } finally {
          c.close();
        }
        ContentValues cv = new ContentValues();
        cv.put("token", corr);
        cv.put("token_lower", corr.toLowerCase(Locale.ROOT));
        cv.put("count", cnt);
        cv.put("penalty", pen + 3);
        cv.put("last_used", now);
        db.insertWithOnConflict(TABLE_WORDS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
      }
      if (isValidToken(orig)) {
        int cnt = 0;
        Cursor c = db.rawQuery(
            "SELECT count FROM " + TABLE_WORDS + " WHERE token = ? LIMIT 1",
            new String[] { orig });
        try {
          if (c.moveToFirst())
            cnt = c.getInt(0);
        } finally {
          c.close();
        }
        ContentValues cv = new ContentValues();
        cv.put("token", orig);
        cv.put("token_lower", orig.toLowerCase(Locale.ROOT));
        cv.put("count", cnt + 2);
        cv.put("penalty", 0);
        cv.put("last_used", now);
        db.insertWithOnConflict(TABLE_WORDS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
      }
    } catch (Throwable _e) {
    }
  }

  public Map<String, Double> queryBigramBoosts(String prevWord) {
    Map<String, Double> boosts = new HashMap<String, Double>();
    if (prevWord == null || prevWord.trim().isEmpty())
      return boosts;
    String prevLower = prevWord.trim().toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    try {
      SQLiteDatabase db = getReadableDatabase();
      Cursor c = db.rawQuery(
          "SELECT next_lower, count, last_used FROM " + TABLE_BIGRAMS
              + " WHERE prev_lower = ? ORDER BY count DESC, last_used DESC LIMIT 20",
          new String[] { prevLower });
      try {
        while (c.moveToNext()) {
          String nl = c.getString(0);
          int cnt = c.getInt(1);
          long lu = c.getLong(2);
          double ageDays = Math.max(0.0, (now - lu) / 86400000.0);
          double decay = 1.0 / (1.0 + 0.15 * ageDays);
          double boost = Math.min(0.40, Math.log1p(cnt) * 0.14 * decay);
          boosts.put(nl, boost);
        }
      } finally {
        c.close();
      }
    } catch (Throwable _e) {
    }
    return boosts;
  }

  public List<ScoredWord> queryNextWordBigrams(String prevWord, int limit) {
    List<ScoredWord> results = new ArrayList<ScoredWord>();
    if (prevWord == null || prevWord.trim().isEmpty())
      return results;
    String prevLower = prevWord.trim().toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    try {
      SQLiteDatabase db = getReadableDatabase();
      Cursor c = db.rawQuery(
          "SELECT next_token, count, last_used FROM " + TABLE_BIGRAMS
              + " WHERE prev_lower = ? ORDER BY count DESC, last_used DESC LIMIT ?",
          new String[] { prevLower, String.valueOf(Math.max(1, limit)) });
      try {
        while (c.moveToNext()) {
          String tok = c.getString(0);
          int cnt = c.getInt(1);
          long lu = c.getLong(2);
          double ageDays = Math.max(0.0, (now - lu) / 86400000.0);
          double decay = 1.0 / (1.0 + 0.15 * ageDays);
          double score = -Math.log1p(cnt) * 0.14 * decay;
          results.add(new ScoredWord(tok, cnt, lu, score));
        }
      } finally {
        c.close();
      }
    } catch (Throwable _e) {
    }
    return results;
  }

  public List<ScoredWord> queryMatches(
      String typed, String prevWord, Map<Character, float[]> keyCoords, int limit) {
    List<ScoredWord> results = new ArrayList<ScoredWord>();
    if (typed == null || typed.isEmpty())
      return results;
    String lower = typed.toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    Map<String, Double> bigramBoosts = queryBigramBoosts(prevWord);
    try {
      SQLiteDatabase db = getReadableDatabase();
      int minLen = Math.max(1, lower.length() - 1);
      int maxLen = lower.length() + 2;
      Cursor c = db.rawQuery(
          "SELECT token, count, penalty, last_used FROM " + TABLE_WORDS
              + " WHERE token_lower LIKE ? OR (LENGTH(token_lower) BETWEEN ? AND ?)"
              + " ORDER BY count DESC, last_used DESC LIMIT 120",
          new String[] { lower + "%", String.valueOf(minLen), String.valueOf(maxLen) });
      try {
        while (c.moveToNext()) {
          String tok = c.getString(0);
          int cnt = c.getInt(1);
          int penalty = c.getInt(2);
          long lu = c.getLong(3);
          String tl = tok.toLowerCase(Locale.ROOT);
          double baseCost;
          if (tl.equals(lower))
            baseCost = 0.0;
          else if (tl.startsWith(lower))
            baseCost = 0.05 + 0.015 * (tl.length() - lower.length());
          else if (lower.length() >= 3) {
            baseCost = KeyboardTypoScorer.damerauLevenshtein(lower, tl, keyCoords);
            if (baseCost > 1.25)
              continue;
          } else {
            continue;
          }
          double ageDays = Math.max(0.0, (now - lu) / 86400000.0);
          double decay = 1.0 / (1.0 + 0.10 * ageDays);
          double freqBonus = Math.min(0.45, Math.log1p(cnt) * 0.12 * decay);
          double recencyBonus = 0.06 * decay;
          double bgBonus = bigramBoosts.containsKey(tl) ? bigramBoosts.get(tl) : 0.0;
          double penaltyCost = penalty * 0.25;
          double score = baseCost + penaltyCost - freqBonus - recencyBonus - bgBonus;
          results.add(new ScoredWord(tok, cnt, lu, score));
        }
      } finally {
        c.close();
      }
    } catch (Throwable _e) {
    }

    Collections.sort(results, new Comparator<ScoredWord>() {
      @Override
      public int compare(ScoredWord a, ScoredWord b) {
        return Double.compare(a.score, b.score);
      }
    });
    if (results.size() > limit)
      return results.subList(0, limit);
    return results;
  }
}
