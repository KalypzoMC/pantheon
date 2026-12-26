package de.kalypzo.pantheon.core.player;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A player joined ({@code from} is null), switched servers, or quit ({@code to} is null). Never both null. */
public record NetworkMove(UUID player, String name, @Nullable String from, @Nullable String to) {}
