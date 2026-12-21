package local.houji.pause;

import static local.houji.pause.MenuAccess.*;

/** No Android runtime needed. See BUILDING.md. */
public final class MenuAccessTest {
  private static int checks;

  private static void check(boolean condition, String scenario) {
    checks++;
    if (!condition) throw new AssertionError(scenario);
  }

  public static void main(String[] args) {
    boolean[] states = {false, true};
    for (boolean locked : states) {
      for (boolean optIn : states) {
        check(resolve(false, locked, optIn) == CLOSED, "screen off");
        MenuAccess expected = locked ? (optIn ? LOCKED : CLOSED) : UNLOCKED;
        check(resolve(true, locked, optIn) == expected, "interactive access");
      }
    }
    for (MenuAccess opened : MenuAccess.values()) {
      check(opened.showsTasks() == (opened == UNLOCKED), "restore list exposure");
      for (MenuAccess current : MenuAccess.values()) {
        String path = opened + " -> " + current;
        boolean mayPause = opened == current && opened != CLOSED;
        check(
            opened.permits(current, 0) == (opened == UNLOCKED && current == UNLOCKED),
            "restore " + path);
        for (int duration : new int[] {1, 15, 30, 60, 120, 1440}) {
          check(opened.permits(current, duration) == mayPause, "pause " + duration + " " + path);
        }
        check(!opened.permits(current, -1), "negative duration " + path);
        check(!opened.permits(current, 1441), "excessive duration " + path);
      }
    }
    System.out.println("MenuAccess: " + checks + " checks passed");
  }
}
