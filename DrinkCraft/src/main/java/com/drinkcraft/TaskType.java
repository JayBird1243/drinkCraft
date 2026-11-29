package com.drinkcraft;

public enum TaskType {
    // ---- Checked by polling player state every half-second
    OBTAIN(true),
    ENTER_NETHER(true),
    ENTER_END(true),
    REACH_Y_BELOW(true),
    REACH_Y_ABOVE(true),
    TRAVEL(true),        // move <amount> blocks (horizontal) from where you were at the spin
    STAND_ON(true),      // stand on top of a <target> block
    ON_FIRE(true),       // be on fire
    RIDE(true),          // be riding a <target> entity
    WEAR(true),          // wear <amount> armour pieces matching <target>
    HEALTH_BELOW(true),  // get down to <amount> hearts or less
    LEVEL(true),         // reach XP level <amount>
    STACK(true),         // gain <amount> more of any ONE item type than you had at the start
    MINE_SET(false),     // mine one of each block in a list (target: "*coal_ore, *iron_ore, ...")
    COLLECT_SET(true),   // hold one of each item in a list at once (target: "a/b, c, d/e" - "/" means either)
    UNIQUE(true),        // hold <amount> different item types in your inventory at once
    HITMAN(true),        // kill your secretly assigned target (special mode)
    ARENA(true),         // everyone is teleported together for a brawl; drinks by death order
    TURBO(true),         // <amount> common/uncommon tasks at once, each its own race
    REGULAR(true),       // "A Regular Task": a simple task where the LAST one gets an annoying debuff
    COINFLIP(true),      // call heads or tails in chat; wrong call drinks
    JUMPSCARE(true),     // disguised as a normal task... then a jumpscare. No penalty
    GIFT(false),         // undescribed: everyone is handed a random item
    ANVIL_KILL(false),   // kill a mob with an anvil you dropped
    RETURN_TO_SENDER(false), // kill a ghast with its own fireball
    MLG(false),          // fall <amount>+ blocks and land in water you placed on the way down
    CURE(false),         // cure a zombie villager
    GOLEM(false),        // build any golem (iron, snow, copper)
    STRUCTURE(true),     // stand inside a <target> structure (e.g. fortress, bastion_remnant, monument)
    LOOT_CHEST(false),   // open (or break) a naturally generated <target> chest (e.g. buried_treasure)
    TRADE(false),        // trade with villagers <amount> times
    LONGSHOT(false),     // hit something with an arrow from <amount>+ blocks away
    BIG_FALL(false),     // survive a fall of <amount>+ blocks
    SIPS(false),         // be the first to drink <amount> sips (counted from when it starts)
    WIN_ROUNDS(false),   // win <amount> normal rounds
    DRY_SPELL(false),    // take no drinks for <amount> minutes
    LOW_HEALTH(false),   // stay alive on 3 hearts or less for <amount> minutes
    BOSS(true),          // a buffed <target> mob with <amount> HP spawns nearby - first to kill it
    TEAM_TRAVEL(true),   // Teams: travel <amount> blocks as a team, every online member staying close and in one world

    // ---- Triggered by events
    CRAFT(false),
    KILL(false),
    EAT(false),
    BREAK(false),
    PLACE(false),
    FISH(false),
    TAME(false),
    BREED(false),
    SLEEP(false),
    DIE(false),          // first to die wins
    JUMP(false),         // jump <amount> times
    SNEAK(false),        // crouch <amount> times
    MATH(false),         // first to type the answer to a random sum in chat
    TRIVIA(false),       // first to type the answer to a trivia question
    UNSCRAMBLE(false),   // first to unscramble a word
    TYPING(false),       // first to type a phrase exactly
    ENCHANT(false),      // enchant an item at an enchanting table
    RULE(false),         // not a race: a rule card (target = rule id) for <amount> minutes
    MODIFIER(false),     // not a race: a modifier (target = modifier id), <amount> = rounds or minutes
    // Story mode (most of these only make sense there)
    OPEN_PORTAL(false),  // place the eye that completes an End portal (story milestone only)
    SLAY_DRAGON(false),  // credited kill of the ender dragon (story legendary only)
    DRAGON_DAMAGE(false),// deal <amount> damage to the dragon (target: any, melee, arrow or bed)
    DESTROY_CRYSTAL(false), // destroy <amount> end crystals
    BARTER(false),       // a piglin picks up a gold ingot you threw
    ANGER(false),        // a <target> mob starts targeting you (e.g. an enderman you looked at)
    PEARL(false),        // teleport <amount>+ blocks with one ender pearl
    BED_BOMB(false),     // blow up a bed in the Nether or the End and still be alive 2 seconds later
    EVAPORATE(false),    // empty a water bucket where water can't exist (the Nether)
    USE(false),          // use or throw a <target> item (e.g. ender_eye)
    HANDOFF(false),      // Teams: a teammate picks up a <target> item you threw
    AVENGER(false);      // Teams: kill the mob that killed your teammate within 60 seconds

    private final boolean polled;

    TaskType(boolean polled) {
        this.polled = polled;
    }

    /** Answered by typing in chat. */
    public boolean isChat() {
        return this == MATH || this == TRIVIA || this == UNSCRAMBLE || this == TYPING;
    }

    public boolean isPolled() {
        return polled;
    }

    /** Whether this task type needs a "target" in config. */
    public boolean needsTarget() {
        return switch (this) {
            case OBTAIN, CRAFT, KILL, EAT, BREAK, PLACE, STAND_ON, RIDE, WEAR, BOSS, RULE, MODIFIER,
                 STRUCTURE, LOOT_CHEST, COLLECT_SET, MINE_SET, ANGER, USE, HANDOFF -> true;
            default -> false;
        };
    }

    /** Only makes sense in Teams: implicitly "team: true" (needs 2+ online players on every team). */
    public boolean isTeamOnly() {
        return this == HANDOFF || this == AVENGER || this == TEAM_TRAVEL;
    }
}
