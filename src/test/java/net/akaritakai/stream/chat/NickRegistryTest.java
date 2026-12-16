package net.akaritakai.stream.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

@Category(UnitTests.class)
public class NickRegistryTest {

  private final AtomicLong now = new AtomicLong(1_000_000);
  private final NickRegistry nicks = new NickRegistry(60_000, now::get);

  @Test
  public void aConnectedHolderKeepsTheNick() {
    nicks.connected("alice-browser");
    nicks.connected("bob-browser");
    assertTrue(nicks.claim("alice-browser", "Alice"));
    assertFalse(nicks.claim("bob-browser", "Alice"));
  }

  @Test
  public void nicksAreComparedIgnoringCase() {
    nicks.connected("a");
    nicks.connected("b");
    assertTrue(nicks.claim("a", "Alice"));
    assertFalse(nicks.claim("b", "aLiCe"));
  }

  @Test
  public void theHolderCanUseItsNickAgain() {
    nicks.connected("a");
    assertTrue(nicks.claim("a", "Alice"));
    assertTrue(nicks.claim("a", "alice"));
  }

  @Test
  public void aSecondConnectionOfTheSameBrowserShares() {
    nicks.connected("a");
    nicks.connected("a");
    assertTrue(nicks.claim("a", "Alice"));
    nicks.disconnected("a");
    nicks.connected("b");
    now.addAndGet(120_000);
    assertFalse("one tab is still open", nicks.claim("b", "Alice"));
  }

  @Test
  public void aNickIsHeldForTheGracePeriodAfterTheLastDisconnect() {
    nicks.connected("a");
    nicks.connected("b");
    assertTrue(nicks.claim("a", "Alice"));
    nicks.disconnected("a");
    now.addAndGet(59_000);
    assertFalse(nicks.claim("b", "Alice"));
    now.addAndGet(1_000);
    assertTrue(nicks.claim("b", "Alice"));
  }

  @Test
  public void reconnectingWithinTheGracePeriodKeepsTheNick() {
    nicks.connected("a");
    assertTrue(nicks.claim("a", "Alice"));
    nicks.disconnected("a");
    now.addAndGet(30_000);
    nicks.connected("a");
    now.addAndGet(120_000);
    nicks.connected("b");
    assertFalse(nicks.claim("b", "Alice"));
    assertTrue(nicks.claim("a", "Alice"));
  }

  @Test
  public void changingNickReleasesTheOldOne() {
    nicks.connected("a");
    nicks.connected("b");
    assertTrue(nicks.claim("a", "Alice"));
    assertTrue(nicks.claim("a", "Alicia"));
    assertTrue(nicks.claim("b", "Alice"));
    assertFalse(nicks.claim("b", "Alicia"));
  }

  @Test
  public void theHolderIsFoundIgnoringCaseAndFollowsTheNick() {
    assertNull(nicks.holder("Alice"));
    nicks.connected("a");
    nicks.connected("b");
    nicks.claim("a", "Alice");
    assertEquals("a", nicks.holder("aLICE"));
    nicks.claim("a", "Alicia");
    assertNull(nicks.holder("Alice"));
    nicks.claim("b", "Alice");
    assertEquals("b", nicks.holder("Alice"));
  }

  @Test
  public void aHolderWhoLeftIsFoundOnlyWhileTheNickIsKept() {
    nicks.connected("a");
    nicks.claim("a", "Alice");
    nicks.disconnected("a");
    now.addAndGet(59_000);
    assertEquals("a", nicks.holder("Alice"));
    now.addAndGet(2_000);
    assertNull(nicks.holder("Alice"));
  }
}
