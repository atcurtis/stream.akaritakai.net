package net.akaritakai.stream.chat;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Which colour each chat client's nick is shown in, in memory only. A client gets its colour with its first message,
 * from a hash of its nick, and keeps it when it changes nick. A client never gets a colour that another has had under
 * the same nick, so somebody who takes over a nick can be told apart from whoever had it before.
 */
final class NickColors {

  static final List<String> COLORS = List.of("Aqua", "Aquamarine", "Chartreuse", "CornflowerBlue", "Salmon",
      "DarkGoldenRod", "DarkOrange", "DeepPink", "Fuchsia", "Gold", "GoldenRod", "GreenYellow", "LimeGreen", "Wheat",
      "Violet", "Yellow", "YellowGreen");

  /** From one colour to the next to try: COLORS has similar ones side by side. */
  private static final int STEP = 14;

  private record Worn(String client, String nick) {} // nick in lower case

  private final Map<Worn, String> worn; // to the colour; the last used is last

  /** Remembers the last {@code capacity} pairs of client and nick: at least as many as the history has messages. */
  NickColors(int capacity) {
    worn = new LinkedHashMap<>(16, 0.75f, true) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<Worn, String> eldest) {
        return size() > capacity;
      }
    };
  }

  /** The colour for a message by {@code client}, or by the server itself (the API, a job, a reply) if that is null. */
  synchronized String color(String client, String nickname) {
    if (nickname == null) {
      return null;
    }
    int arrow = nickname.indexOf('\u2794'); // a private message: "sender➔recipient"
    String nick = arrow > 0 ? nickname.substring(0, arrow) : nickname;
    String key = nick.toLowerCase(Locale.ROOT);
    Worn now = new Worn(client != null ? client : "server:" + key, key);
    String color = worn.get(now);
    if (color == null) {
      Set<String> taken = new HashSet<>();
      for (Map.Entry<Worn, String> e : worn.entrySet()) {
        if (e.getKey().client().equals(now.client())) {
          color = e.getValue();
        } else if (e.getKey().nick().equals(key)) {
          taken.add(e.getValue());
        }
      }
      if (color == null || taken.contains(color)) {
        color = choose(nick, taken);
      }
      worn.put(now, color);
    }
    return color;
  }

  private static String choose(String nick, Set<String> taken) {
    int first = (int) (Math.abs(hash(nick)) % COLORS.size());
    for (int i = 0; i < COLORS.size(); i++) {
      String color = COLORS.get((first + i * STEP) % COLORS.size());
      if (!taken.contains(color)) {
        return color;
      }
    }
    return COLORS.get(first); // more clients have had this nick than there are colours
  }

  /** The hash the chat page used when it chose the colours, with JavaScript's arithmetic: only the shift is 32-bit. */
  private static long hash(String nick) {
    long hash = 0;
    for (int i = 0; i < nick.length(); i++) {
      hash = ((int) hash << 5) - hash + nick.charAt(i);
    }
    return hash;
  }
}
