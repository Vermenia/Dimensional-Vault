package com.vermenia.dimensionalvault.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.vermenia.dimensionalvault.DimensionalVault;
import com.vermenia.dimensionalvault.item.StorageRingItem;
import com.vermenia.dimensionalvault.registry.ModDataComponents;
import com.vermenia.dimensionalvault.registry.ModItems;
import com.vermenia.dimensionalvault.storage.RingData;
import com.vermenia.dimensionalvault.storage.RingOperations;
import com.vermenia.dimensionalvault.storage.StorageVault;
import com.vermenia.dimensionalvault.storage.VaultAccess;
import com.vermenia.dimensionalvault.storage.VaultDataFormat;
import com.vermenia.dimensionalvault.storage.VaultSavedData;
import com.vermenia.dimensionalvault.storage.VaultTransferManager;
import java.io.IOException;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class VaultCommands {
    private VaultCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("dimensionalvault")
                .then(Commands.literal("info").executes(VaultCommands::info))
                .then(Commands.literal("copy").executes(VaultCommands::copy))
                .then(Commands.literal("share")
                        .then(Commands.argument("player", EntityArgument.player()).executes(VaultCommands::share)))
                .then(Commands.literal("audit").executes(VaultCommands::audit))
                .then(Commands.literal("migrate")
                        .then(Commands.literal("export").executes(VaultCommands::exportVault))
                        .then(Commands.literal("import")
                                .then(Commands.argument("storage_id", UuidArgument.uuid())
                                        .executes(VaultCommands::importVault))))
                .then(Commands.literal("access")
                        .then(Commands.literal("private").executes(context -> setAccess(context, VaultAccess.AccessMode.PRIVATE)))
                        .then(Commands.literal("public").executes(context -> setAccess(context, VaultAccess.AccessMode.PUBLIC))))
                .then(Commands.literal("transfer")
                        .then(Commands.argument("player", EntityArgument.player()).executes(VaultCommands::transfer))));
    }

    private static int exportVault(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandTarget target = target(context.getSource());
        if (target == null) {
            return 0;
        }
        if (!target.ringData().master()) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.master_required"));
            return 0;
        }
        if (!canManage(target)) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.manage_denied"));
            return 0;
        }

        StorageVault.IntegrityReport integrity = target.savedData().vault().verifyIntegrity();
        if (!integrity.valid()) {
            context.getSource().sendFailure(Component.translatable(
                    "command.dimensionalvault.migrate.export_invalid",
                    integrity.problem()
            ));
            return 0;
        }

        try {
            VaultTransferManager.ExportedPackage exported = VaultTransferManager.exportVault(
                    target.player().serverLevel(),
                    target.ringData().storageId(),
                    target.savedData()
            );
            DimensionalVault.LOGGER.info(
                    "Player {} exported dimensional vault {} to {}",
                    target.player().getGameProfile().getName(),
                    exported.storageId(),
                    exported.relativePath()
            );
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.dimensionalvault.migrate.export_success",
                    exported.storageId().toString(),
                    exported.stats().itemCount(),
                    exported.stats().typeCount(),
                    exported.relativePath(),
                    exported.storageId().toString()
            ), false);
            return 1;
        } catch (IOException | RuntimeException exception) {
            DimensionalVault.LOGGER.error(
                    "Failed to export dimensional vault {}",
                    target.ringData().storageId(),
                    exception
            );
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.migrate.io_failed"));
            return 0;
        }
    }

    private static int importVault(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ItemStack ring = heldUninitializedRing(player);
        if (ring.isEmpty()) {
            source.sendFailure(Component.translatable(
                    heldRing(player).isEmpty()
                            ? "command.dimensionalvault.no_ring"
                            : "command.dimensionalvault.migrate.blank_ring_required"
            ));
            return 0;
        }

        UUID storageId = UuidArgument.getUuid(context, "storage_id");
        VaultTransferManager.ImportResult result;
        try {
            result = VaultTransferManager.importVault(
                    player.serverLevel(),
                    storageId,
                    player.getUUID(),
                    source.hasPermission(2)
            );
        } catch (IOException | RuntimeException exception) {
            DimensionalVault.LOGGER.error("Failed to import dimensional vault transfer {}", storageId, exception);
            source.sendFailure(Component.translatable("command.dimensionalvault.migrate.io_failed"));
            return 0;
        }

        if (!result.success()) {
            String key = switch (result.status()) {
                case NOT_FOUND -> "command.dimensionalvault.migrate.not_found";
                case INVALID -> "command.dimensionalvault.migrate.invalid";
                case UNSUPPORTED_VERSION -> "command.dimensionalvault.migrate.unsupported_version";
                case INCOMPATIBLE_CONTENT -> "command.dimensionalvault.migrate.incompatible";
                case CONFLICT -> "command.dimensionalvault.migrate.conflict";
                case OWNER_MISMATCH -> "command.dimensionalvault.migrate.owner_mismatch";
                case SUCCESS, RECOVERED -> throw new IllegalStateException("Successful import has no failure message");
            };
            source.sendFailure(Component.translatable(
                    key,
                    storageId.toString(),
                    VaultTransferManager.relativePackagePath(storageId),
                    result.formatVersion()
            ));
            return 0;
        }

        StorageVault.Stats stats = result.stats();
        ring.set(
                ModDataComponents.RING_DATA.get(),
                new RingData(storageId, stats.itemCount(), stats.typeCount(), true)
        );
        player.getInventory().setChanged();
        boolean recovered = result.status() == VaultTransferManager.ImportStatus.RECOVERED;
        DimensionalVault.LOGGER.info(
                "Player {} {} dimensional vault {} with {} items across {} variants",
                player.getGameProfile().getName(),
                recovered ? "reattached" : "imported",
                storageId,
                stats.itemCount(),
                stats.typeCount()
        );
        source.sendSuccess(() -> Component.translatable(
                recovered
                        ? "command.dimensionalvault.migrate.recover_success"
                        : "command.dimensionalvault.migrate.import_success",
                storageId.toString(),
                stats.itemCount(),
                stats.typeCount()
        ), false);
        return 1;
    }

    private static int copy(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandTarget target = target(context.getSource());
        if (target == null) {
            return 0;
        }
        if (!target.ringData().master()) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.master_required"));
            return 0;
        }
        if (!canManage(target)) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.manage_denied"));
            return 0;
        }

        target.savedData().setAccessMode(
                target.player().getUUID(),
                isAdministrator(target),
                VaultAccess.AccessMode.PUBLIC
        );
        ItemStack childRing = createChildRing(target.ringData());
        if (!target.player().getInventory().add(childRing)) {
            target.player().drop(childRing, false);
        }
        context.getSource().sendSuccess(
                () -> Component.translatable("command.dimensionalvault.copy_success"),
                true
        );
        return 1;
    }

    private static int share(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandTarget target = target(context.getSource());
        if (target == null) {
            return 0;
        }
        if (!target.ringData().master()) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.master_required"));
            return 0;
        }
        if (!canManage(target)) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.manage_denied"));
            return 0;
        }

        ServerPlayer recipient = EntityArgument.getPlayer(context, "player");
        target.savedData().setAccessMode(
                target.player().getUUID(),
                isAdministrator(target),
                VaultAccess.AccessMode.PUBLIC
        );
        ItemStack childRing = createChildRing(target.ringData());
        if (!recipient.getInventory().add(childRing)) {
            recipient.drop(childRing, false);
        }
        recipient.displayClientMessage(Component.translatable(
                "command.dimensionalvault.share_received",
                target.player().getDisplayName()
        ), false);
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.dimensionalvault.share_success",
                recipient.getDisplayName()
        ), true);
        return 1;
    }

    private static ItemStack createChildRing(RingData ringData) {
        ItemStack childRing = ModItems.STORAGE_RING.get().getDefaultInstance();
        childRing.set(ModDataComponents.RING_DATA.get(), ringData.asChild());
        return childRing;
    }

    private static int info(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandTarget target = target(context.getSource());
        if (target == null) {
            return 0;
        }
        VaultSavedData data = target.savedData();
        if (!canAccess(target)) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.access_denied"));
            return 0;
        }
        StorageVault.Stats stats = data.vault().stats();
        Component owner = data.access().ownerId() == null
                ? Component.translatable("command.dimensionalvault.owner.unowned")
                : Component.literal(data.access().ownerId().toString());
        Component mode = Component.translatable(
                data.access().mode() == VaultAccess.AccessMode.PUBLIC
                        ? "container.dimensionalvault.access.public"
                        : "container.dimensionalvault.access.private"
        );
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.dimensionalvault.info",
                target.ringData().storageId().toString(),
                stats.itemCount(),
                stats.typeCount(),
                mode,
                owner,
                VaultDataFormat.CURRENT_VERSION
        ), false);
        RingOperations.syncStats(target.player(), target.ringData().storageId(), stats);
        return 1;
    }

    private static int audit(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandTarget target = target(context.getSource());
        if (target == null) {
            return 0;
        }
        if (!canManage(target)) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.manage_denied"));
            return 0;
        }
        StorageVault.IntegrityReport report = target.savedData().vault().verifyIntegrity();
        if (!report.valid()) {
            DimensionalVault.LOGGER.error(
                    "Vault integrity audit failed for {}: {} (calculated total {}, variants {})",
                    target.ringData().storageId(),
                    report.problem(),
                    report.calculatedTotal(),
                    report.calculatedVariants()
            );
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.audit_failed", report.problem()));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.dimensionalvault.audit_ok",
                report.calculatedTotal(),
                report.calculatedVariants()
        ), false);
        return 1;
    }

    private static int setAccess(CommandContext<CommandSourceStack> context, VaultAccess.AccessMode mode) throws CommandSyntaxException {
        CommandTarget target = target(context.getSource());
        if (target == null) {
            return 0;
        }
        if (!target.ringData().master()) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.master_required"));
            return 0;
        }
        if (!target.savedData().setAccessMode(target.player().getUUID(), isAdministrator(target), mode)) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.manage_denied"));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.dimensionalvault.access_changed",
                Component.translatable(
                        mode == VaultAccess.AccessMode.PUBLIC
                                ? "container.dimensionalvault.access.public"
                                : "container.dimensionalvault.access.private"
                )
        ), true);
        return 1;
    }

    private static int transfer(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandTarget target = target(context.getSource());
        if (target == null) {
            return 0;
        }
        if (!target.ringData().master()) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.master_required"));
            return 0;
        }
        ServerPlayer newOwner = EntityArgument.getPlayer(context, "player");
        if (!target.savedData().transferOwnership(
                target.player().getUUID(),
                isAdministrator(target),
                newOwner.getUUID()
        )) {
            context.getSource().sendFailure(Component.translatable("command.dimensionalvault.manage_denied"));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.dimensionalvault.owner_changed",
                newOwner.getDisplayName()
        ), true);
        return 1;
    }

    private static CommandTarget target(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack ring = heldRing(player);
        if (ring.isEmpty()) {
            source.sendFailure(Component.translatable("command.dimensionalvault.no_ring"));
            return null;
        }
        RingData ringData = ring.get(ModDataComponents.RING_DATA.get());
        if (ringData == null) {
            source.sendFailure(Component.translatable("command.dimensionalvault.uninitialized"));
            return null;
        }
        VaultSavedData savedData = VaultSavedData.get(player.serverLevel(), ringData.storageId());
        savedData.claimIfUnowned(player.getUUID());
        return new CommandTarget(source, player, ring, ringData, savedData);
    }

    private static ItemStack heldRing(ServerPlayer player) {
        ItemStack mainHand = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (mainHand.getItem() instanceof StorageRingItem) {
            return mainHand;
        }
        ItemStack offHand = player.getItemInHand(InteractionHand.OFF_HAND);
        return offHand.getItem() instanceof StorageRingItem ? offHand : ItemStack.EMPTY;
    }

    private static ItemStack heldUninitializedRing(ServerPlayer player) {
        ItemStack mainHand = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (mainHand.getItem() instanceof StorageRingItem
                && mainHand.get(ModDataComponents.RING_DATA.get()) == null) {
            return mainHand;
        }
        ItemStack offHand = player.getItemInHand(InteractionHand.OFF_HAND);
        return offHand.getItem() instanceof StorageRingItem
                && offHand.get(ModDataComponents.RING_DATA.get()) == null
                ? offHand
                : ItemStack.EMPTY;
    }

    private static boolean canAccess(CommandTarget target) {
        return RingOperations.canAccess(
                target.ringData(),
                target.savedData(),
                target.player().getUUID(),
                isAdministrator(target)
        );
    }

    private static boolean canManage(CommandTarget target) {
        return RingOperations.canManage(
                target.ringData(),
                target.savedData(),
                target.player().getUUID(),
                isAdministrator(target)
        );
    }

    private static boolean isAdministrator(CommandTarget target) {
        return target.source().hasPermission(2);
    }

    private record CommandTarget(
            CommandSourceStack source,
            ServerPlayer player,
            ItemStack ring,
            RingData ringData,
            VaultSavedData savedData
    ) {
    }
}
