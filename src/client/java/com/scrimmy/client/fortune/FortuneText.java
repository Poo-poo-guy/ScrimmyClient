package com.scrimmy.client.fortune;

import com.scrimmy.client.theme.RarityColors;

import java.util.List;
import java.util.random.RandomGenerator;

public final class FortuneText {
    private static final List<String> COMMON = List.of(
            "Good winds ahead. Fly north.",
            "Today is a good day for caves.",
            "Your elytra believes in you.",
            "Check your firework count before you leave.",
            "A quiet chunk hides a loud secret.",
            "Trust the cave, not the surface.",
            "Fly low, see more.",
            "Someone dug a tunnel nearby. It was not you.",
            "The next ridge has something. Probably.",
            "Totems are cheaper than regret.",
            "Mending is a lifestyle.",
            "The best base is the one nobody looked for.",
            "Sand, gravel and patience.",
            "Look up, then look down.",
            "Your next lead is one chunk away.",
            "Pack a spare elytra. You know why.",
            "Eat something before you fly.",
            "Lava is not a landing strip.",
            "Fortune favors the one who flies.",
            "Forecast: clear skies, cloudy motives."
    );
    private static final List<String> RARE = List.of(
            "Media base today.",
            "Media base nearby. Bring a camera.",
            "Someone rich is hiding something close. Allegedly.",
            "A streamer is live right now. Wave.",
            "You will meet a person with far too many shulkers.",
            "A gold-trimmed hideout awaits. Probably a media base.",
            "Rumor says a stash sits under three layers of obsidian.",
            "Today a media base finds you."
    );
    private static final List<String> LEGENDARY = List.of(
            "The server gods smile on your elytra.",
            "Legendary luck today. Go roll the dice.",
            "Today the media base is wide open.",
            "You are the main character of this chunk."
    );

    private static final List<String> HINTS = List.of(
            "Feeling lucky? Press %s.",
            "Need a destination? Press %s.",
            "Let fate pick your route: %s.",
            "Press %s and see where the wind takes you."
    );

    public static int pickHint(RandomGenerator random, int previous) {
        if (previous < 0 || previous >= HINTS.size()) return random.nextInt(HINTS.size());
        int index = random.nextInt(HINTS.size() - 1);
        return index < previous ? index : index + 1;
    }

    public static String hint(int index, String key) {
        return HINTS.get(index).formatted(key);
    }

    public record Pick(String text, int glow) {}

    private FortuneText() {}

    public static Pick pick(RandomGenerator random) {
        int weight = random.nextInt(100);
        if (weight < 80) return new Pick(COMMON.get(random.nextInt(COMMON.size())), 0);
        if (weight < 97) return new Pick(RARE.get(random.nextInt(RARE.size())), RarityColors.RARE);
        return new Pick(LEGENDARY.get(random.nextInt(LEGENDARY.size())), RarityColors.LEGENDARY);
    }
}
