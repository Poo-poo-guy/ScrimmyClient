package com.scrimmy.client.rtp;

import java.util.Arrays;
import java.util.List;

/** Chat commands and their order when cycling. */
public enum RtpCommand {
    DEFAULT("Default", "/rtp"),
    ASIA("Asia", "/rtp asia"),
    EAST("East", "/rtp east"),
    EU_CENTRAL("EU Central", "/rtp eu central"),
    EU_WEST("EU West", "/rtp eu west"),
    OCEANIA("Oceania", "/rtp oceania"),
    WEST("West", "/rtp west");

    private static final RtpCommand[] ORDER = values();
    private final String label, text;

    RtpCommand(String label, String text) {
        this.label = label;
        this.text = text;
    }

    public String label() { return label; }
    public String text() { return text; }

    public static String[] labels() {
        return Arrays.stream(ORDER).map(RtpCommand::label).toArray(String[]::new);
    }

    public static RtpCommand forLabel(String label) {
        for (RtpCommand command : ORDER) if (command.label.equals(label)) return command;
        return DEFAULT;
    }

    public static RtpCommand nextEnabled(List<String> enabled, RtpCommand previous) {
        int start = previous == null ? 0 : previous.ordinal() + 1;
        for (int i = 0; i < ORDER.length; i++) {
            RtpCommand candidate = ORDER[(start + i) % ORDER.length];
            if (enabled.contains(candidate.label)) return candidate;
        }
        return DEFAULT;
    }
}
