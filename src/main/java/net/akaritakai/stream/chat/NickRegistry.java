package net.akaritakai.stream.chat;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Which chat client holds which nick, in memory only. A client (one browser tab, identified by an id
 * it sends, or one connection when it sends none) holds the nick it last used while it has an
 * open connection, and for a grace period after its last one closes, so a reload or a dropped
 * connection doesn't lose it. Nicks are compared ignoring case; a client holds one nick at a time.
 */
public final class NickRegistry {

  private static final class Client {
    int connections;
    long lastDisconnect;
    String nick; // lower case, or null
  }

  private final long graceMs;
  private final LongSupplier clock;
  private final Map<String, Client> clients = new HashMap<>();
  private final Map<String, String> holders = new HashMap<>(); // lower-case nick -> client

  NickRegistry(long graceMs, LongSupplier clock) {
    this.graceMs = graceMs;
    this.clock = clock;
  }

  public synchronized void connected(String client) {
    clients.computeIfAbsent(client, k -> new Client()).connections++;
  }

  public synchronized void disconnected(String client) {
    Client c = clients.get(client);
    if (c == null) return;
    if (c.connections > 0) c.connections--;
    if (c.connections == 0) c.lastDisconnect = clock.getAsLong();
    prune();
  }

  /** Gives {@code nick} to {@code client}; false, changing nothing, if another client holds it. */
  public synchronized boolean claim(String client, String nick) {
    String key = nick.toLowerCase(Locale.ROOT);
    String holder = holders.get(key);
    if (holder != null && !holder.equals(client) && isActive(clients.get(holder))) return false;
    if (holder != null && !holder.equals(client)) release(holder);
    Client c = clients.computeIfAbsent(client, k -> new Client());
    if (c.nick != null && !c.nick.equals(key)) holders.remove(c.nick);
    c.nick = key;
    holders.put(key, client);
    return true;
  }

  /** The client that holds {@code nick}, or null if nobody does. Others must never see the result: it is a secret. */
  public synchronized String holder(String nick) {
    String holder = holders.get(nick.toLowerCase(Locale.ROOT));
    return holder != null && isActive(clients.get(holder)) ? holder : null;
  }

  private boolean isActive(Client c) {
    return c != null && (c.connections > 0 || clock.getAsLong() - c.lastDisconnect < graceMs);
  }

  private void release(String client) {
    Client c = clients.remove(client);
    if (c != null && c.nick != null) holders.remove(c.nick, client);
  }

  /** Forgets clients that have been gone longer than the grace period. */
  private void prune() {
    clients.entrySet().removeIf(e -> {
      if (isActive(e.getValue())) return false;
      if (e.getValue().nick != null) holders.remove(e.getValue().nick, e.getKey());
      return true;
    });
  }
}
