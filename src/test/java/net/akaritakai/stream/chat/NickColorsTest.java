package net.akaritakai.stream.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.util.HashSet;
import java.util.Set;

import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

@Category(UnitTests.class)
public class NickColorsTest {

  private final NickColors colors = new NickColors(100);

  @Test
  public void theFirstColorIsTheOneThePageUsedToChoose() {
    assertEquals("Salmon", colors.color("Alice", "Alice"));
    assertEquals("Chartreuse", colors.color("Bob", "Bob"));
    assertEquals("Salmon", colors.color("Robin", "Robin"));
    assertEquals("LimeGreen", colors.color("a", "a"));
    assertEquals("GreenYellow", colors.color("A much longer nickname than most", "A much longer nickname than most"));
    assertEquals("Salmon", colors.color("\ud83e\udd16", "\ud83e\udd16"));
    assertEquals("Aqua", colors.color("\ud83e\uddde", "\ud83e\uddde"));
  }

  @Test
  public void aClientKeepsItsColorUnderAnotherNick() {
    String color = colors.color("a", "Alice");
    assertEquals(color, colors.color("a", "Bob"));
    assertEquals(color, colors.color("a", "Alice"));
  }

  @Test
  public void whoeverTakesANickGetsAnotherColorAndSoDoesTheNext() {
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < NickColors.COLORS.size(); i++) {
      seen.add(colors.color("client" + i, i % 2 == 0 ? "Alice" : "ALICE"));
    }
    assertEquals(NickColors.COLORS.size(), seen.size());
  }

  @Test
  public void aClientWhoseColorMatchesAnEarlierHoldersGetsAnother() {
    String alice = colors.color("a", "Alice");
    String same = null;
    for (int i = 0; same == null; i++) { // a nick that happens to have Alice's colour
      if (alice.equals(new NickColors(1).color("x", "n" + i))) {
        same = "n" + i;
      }
    }
    assertEquals(alice, colors.color("b", same));
    assertNotEquals(alice, colors.color("b", "Alice"));
    assertEquals("Alice keeps hers", alice, colors.color("a", "Alice"));
  }

  @Test
  public void aPrivateMessageHasTheSendersColor() {
    assertEquals(colors.color("a", "Alice"), colors.color("a", "Alice\u2794Bob"));
    assertNotEquals(colors.color("a", "Alice"), colors.color("b", "Alice\u2794Bob"));
  }

  @Test
  public void theServerDoesNotGetTheColorOfAViewerWithTheSameNick() {
    assertNotEquals(colors.color("a", "Alice"), colors.color(null, "Alice"));
    assertEquals(colors.color(null, "Bot"), colors.color(null, "Bot"));
  }

  @Test
  public void thoseWhoSpokeLongestAgoAreForgotten() {
    NickColors two = new NickColors(2);
    String alice = two.color("a", "Alice");
    two.color("b", "Bob");
    two.color("a", "Alice");
    two.color("c", "Carol"); // b is forgotten, not a
    assertNotEquals(alice, two.color("d", "Alice"));
  }
}
