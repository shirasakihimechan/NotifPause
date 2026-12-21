package local.houji.pause;

/** Access for a single notification gesture. Re-evaluate before applying it. */
enum MenuAccess {
  CLOSED,
  LOCKED,
  UNLOCKED;

  static MenuAccess resolve(boolean interactive, boolean locked, boolean optIn) {
    if (!interactive) return CLOSED;
    if (!locked) return UNLOCKED;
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
