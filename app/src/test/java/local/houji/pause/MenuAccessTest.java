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
    for (boolean showing : states)
      for (boolean deviceLocked : states)
        for (boolean face : states)
          for (boolean optIn : states) {
            String scenario =
                "showing="
                    + showing
                    + " locked="
                    + deviceLocked
                    + " face="
                    + face
                    + " optIn="
                    + optIn;
            check(
                resolve(false, showing, deviceLocked, face, optIn) == CLOSED,
                "screen off " + scenario);
            MenuAccess result = resolve(true, showing, deviceLocked, face, optIn);
            if (showing) {
              check(!result.showsTasks(), "keyguard privacy " + scenario);
              check(
                  result.permits(result, 15) == (optIn || (face && !deviceLocked)),
                  "keyguard pause " + scenario);
            } else {
              check(result == (deviceLocked ? CLOSED : UNLOCKED), "off keyguard " + scenario);
            }
          }
    MenuAccess verified = resolve(true, true, false, true, false);
    check(!verified.permits(resolve(true, true, true, true, false), 15), "device locked again");
    check(!verified.permits(resolve(true, true, false, false, false), 15), "face lost");
    check(
        !verified.permits(resolve(false, true, false, true, false), 15),
        "screen off after selection");
    check(!verified.permits(verified, 0), "no recovery before dismissing keyguard");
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
