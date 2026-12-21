package local.houji.pause;

/** Access for a single notification gesture. Re-evaluate before applying it. */
enum MenuAccess {
  CLOSED,
  LOCKED,
  UNLOCKED;

  static MenuAccess resolve(
      boolean interactive,
      boolean showing,
      boolean deviceLocked,
      boolean faceVerified,
      boolean optIn) {
    if (!interactive) return CLOSED;
    if (!showing) return deviceLocked ? CLOSED : UNLOCKED;
    // A verified face can pause on the keyguard, but task history stays private.
    if (!deviceLocked && faceVerified) return LOCKED;
    return optIn ? LOCKED : CLOSED;
  }

  boolean showsTasks() {
    return this == UNLOCKED;
  }

  boolean permits(MenuAccess current, int minutes) {
    if (this == CLOSED || current != this) return false;
    if (minutes == 0) return showsTasks();
    return minutes > 0 && minutes <= 1440;
  }
}
