package dev.yg.antiprinter.mixin;

import dev.yg.antiprinter.PlayerProfile;
import dev.yg.antiprinter.ProfileStore;
import dev.yg.antiprinter.SwingRegistry;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tracks the inbound punch (arm swing) packet so placements can be correlated
 * with it.
 * <p>
 * A real client calls {@code swingArm()} for every block interaction it performs,
 * so an honest build always has a punch shortly before the use-item packet. The
 * Litematica printer path builds the use-item packet itself and skips the swing,
 * which makes the missing swing a very clean discriminator.
 * <p>
 * In 26.3 the old {@code ServerboundSwingPacket} was replaced by the parameterless
 * {@code ServerboundPunchPacket} handled by {@code handlePunch}.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {

    @Inject(method = "handlePunch", at = @At("HEAD"))
    private void antiprinter$recordSwing(ServerboundPunchPacket packet, CallbackInfo ci) {
        ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).getPlayer();
        if (player == null) {
            return;
        }
        SwingRegistry.markSwing();
        PlayerProfile profile = ProfileStore.getIfPresent(player.getUUID());
        if (profile == null) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        int tick = server == null ? 0 : server.getTickCount();
        profile.onSwing(tick);
    }
}
