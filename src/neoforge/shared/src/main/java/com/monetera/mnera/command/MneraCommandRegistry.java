package com.monetera.mnera.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;

/**
 * Open subcommand extension registry for the {@code /mnera} Brigadier command tree.
 * Addon mods may attach domain-specific subcommands (e.g. {@code /mnera loan}, {@code /mnera tax})
 * without modifying {@link MneraCommands}.
 */
public final class MneraCommandRegistry {

    private static final List<Consumer<LiteralArgumentBuilder<CommandSourceStack>>> EXTENSIONS =
            new CopyOnWriteArrayList<>();

    private MneraCommandRegistry() {
    }

    /** Registers a callback that attaches additional subcommands onto the {@code /mnera} root node. */
    public static void registerSubcommand(Consumer<LiteralArgumentBuilder<CommandSourceStack>> registrar) {
        EXTENSIONS.add(Objects.requireNonNull(registrar, "registrar must not be null"));
    }

    /** Applies all registered external subcommands onto {@code root}. */
    public static void applyAll(LiteralArgumentBuilder<CommandSourceStack> root) {
        if (root == null) {
            return;
        }
        for (Consumer<LiteralArgumentBuilder<CommandSourceStack>> registrar : EXTENSIONS) {
            registrar.accept(root);
        }
    }
}
