package com.google.android.exoplayer2.upstream;

import androidx.annotation.Nullable;
import java.nio.charset.Charset;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The start of an error answer's body, for the app's diagnostics: a server that refuses or fails may say why there. electriceel
 * HGQ3663D: a live stream's segments answered with HTTP 503, 24 of them, and nothing told whether the server named a reason.
 */
public final class HttpErrorBody {

  /** The most of it that's read. */
  public static final int MAX_BYTES = 512;
  /** It mostly comes with the headers: not waited for longer, the load's next try waits for it. */
  public static final int WAIT_MS = 300;

  private static final int MAX_LENGTH = 120;
  private static final Charset UTF_8 = Charset.forName("UTF-8");

  private HttpErrorBody() {}

  /**
   * Whether an answer's body is to be read: of a request refused (401, 403), or one the server failed (5xx), not told to be empty.
   */
  public static boolean isRead(int responseCode, @Nullable Map<String, List<String>> headers) {
    if (responseCode != 401 && responseCode != 403 && responseCode < 500) {
      return false;
    }

    if (headers != null) {
      for (Map.Entry<String, List<String>> header : headers.entrySet()) {
        if ("content-length".equalsIgnoreCase(header.getKey())) {
          List<String> values = header.getValue();
          return values == null || values.isEmpty() || !"0".equals(values.get(0));
        }
      }
    }

    return true;
  }

  /**
   * As one line of text, with no HTML tags: null for none.
   */
  @Nullable
  public static String toText(byte[] body, int length) {
    String text = new String(body, 0, length, UTF_8);

    if (text.trim().toLowerCase(Locale.ROOT).startsWith("<")) {
      // A page's style and script aren't a reason, nor is a tag cut off by the end
      text = text.replaceAll("(?is)<(style|script)\\b.*?(</\\1>|$)", " ").replaceAll("(?s)<[^>]*(>|$)", " ");
    }

    text = text.replaceAll("[\\p{Cntrl}\\s\\uFFFD]+", " ").trim();

    if (text.isEmpty()) {
      return null;
    }

    return text.length() > MAX_LENGTH ? text.substring(0, MAX_LENGTH) + "…" : text;
  }
}
