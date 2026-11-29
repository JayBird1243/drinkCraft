package com.drinkcraft;

/** Everything tracked about one player over the night (used for scores and awards). */
public final class PlayerStats {
    public String name;

    public int points;
    public int sips;
    public int wins;
    public int legendaryWins;
    public int hitmanWins;
    public int bossWins;
    public int craftWins;
    public int dragonKills;   // story mode: credited with killing the ender dragon
    public long fastestWinMs = Long.MAX_VALUE;
    public int bestStreak;

    public int deaths;
    public int mobKills;
    public int blocksBroken;
    public int ruleBreaks;
    public int lastPlaces;
    public int timesOnFire;

    public PlayerStats(String name) {
        this.name = name;
    }
}
