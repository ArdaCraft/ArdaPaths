package space.ajcool.ardapaths.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import me.lucko.fabric.api.permissions.v0.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionLevel;
import space.ajcool.ardapaths.ArdaPaths;
import space.ajcool.ardapaths.core.backup.BackupJobRunner;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * Registers and handles ArdaPaths server commands.
 */
public class ArdaPathsCommand {

    /**
     * Async backup job runner used by command executions.
     */
    private static final BackupJobRunner BACKUP_RUNNER = new BackupJobRunner();

    /**
     * Registers the root {@code /ardapaths} command tree.
     *
     * @param dispatcher command dispatcher for the active server
     */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("ardapaths")
                .requires(source -> Permissions.check(source, ArdaPaths.MOD_EDIT_PERMISSION, PermissionLevel.GAMEMASTERS))
                .then(literal("backup")
                        .executes(context -> backup(context, false))
                        .then(literal("full")
                                .executes(context -> backup(context, true))))
                .then(literal("restore")
                        .executes(context -> restore(context, null, false))
                        .then(literal("hard")
                                .executes(context -> restore(context, null, true)))
                        .then(argument("file", StringArgumentType.string())
                                .suggests((_, builder) -> {
                                    BACKUP_RUNNER.listBackupZipNames().forEach(builder::suggest);
                                    return builder.buildFuture();
                                })
                                .executes(context -> restore(context, StringArgumentType.getString(context, "file"), false))
                                .then(literal("hard")
                                        .executes(context -> restore(context, StringArgumentType.getString(context, "file"), true)))))
                .then(literal("time")
                        .executes(context -> time(context, false))
                        .then(literal("update")
                                .executes(context -> time(context, true)))));
    }

    /**
     * Runs a marker time audit ({@code /ardapaths time}) or update ({@code /ardapaths time update}).
     *
     * <p>The audit counts markers holding Shire Reckoning (default) and legacy Gregorian times. The update adds a
     * converted Shire Reckoning time to every entry that only has a Gregorian time; markers without a time are left
     * untouched.</p>
     *
     * @param context command context
     * @param update  whether Gregorian-only entries should be converted
     * @return command result
     */
    private static int time(CommandContext<CommandSourceStack> context, boolean update) {
        BackupJobRunner.JobStartResult result = BACKUP_RUNNER.tryStartTimeJob(context.getSource(), update);

        if (!result.started()) {
            context.getSource().sendSuccess(() -> Component.literal("An ArdaPaths job is already in progress: " + result.snapshot().format()), false);
            return 0;
        }

        context.getSource().sendSuccess(() -> Component.literal("ArdaPaths marker time " + (update ? "update" : "scan") + " started; results will follow."), false);
        return 1;
    }

    /**
     * Runs a backup command.
     *
     * @param context command context
     * @param full    whether the scan cache should be ignored
     * @return command result
     */
    private static int backup(CommandContext<CommandSourceStack> context, boolean full) {
        BackupJobRunner.JobStartResult result = BACKUP_RUNNER.tryStartBackup(context.getSource(), full);

        if (!result.started()) {
            context.getSource().sendSuccess(() -> Component.literal("An ArdaPaths job is already in progress: " + result.snapshot().format()), false);
            return 0;
        }

        context.getSource().sendSuccess(() -> Component.literal("ArdaPaths backup started" + (full ? " with full scan" : "") + "; progress in server log."), false);
        return 1;
    }

    /**
     * Runs a restore command.
     *
     * @param context command context
     * @param file    optional historical zip file name
     * @param hard    whether stale markers should be deleted
     * @return command result
     */
    private static int restore(CommandContext<CommandSourceStack> context, String file, boolean hard) {
        BackupJobRunner.JobStartResult result = BACKUP_RUNNER.tryStartRestore(context.getSource(), file, hard);

        if (!result.started()) {
            context.getSource().sendSuccess(() -> Component.literal("An ArdaPaths job is already in progress: " + result.snapshot().format()), false);
            return 0;
        }

        context.getSource().sendSuccess(() -> Component.literal("ArdaPaths restore started" + (hard ? " in hard mode" : "") + "; progress in server log."), false);
        return 1;
    }
}
