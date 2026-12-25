package me.yuhan8954.flashback.mixin;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.netty.util.concurrent.GenericFutureListener;
import me.yuhan8954.flashback.recording.ReplayRecorder;

@Mixin(NetworkManager.class)
public abstract class MixinNetworkManager {

    @Shadow
    public abstract INetHandler getNetHandler();

    // Observe actual dispatch, including the immediate priority path. A queued packet may
    // otherwise be counted in a checkpoint several client ticks before it is applied.
    @WrapOperation(
        method = { "processReceivedPackets",
            "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/Packet;)V" },
        at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Packet;processPacket(Lnet/minecraft/network/INetHandler;)V"),
        require = 2)
    private void flashback$dispatch(Packet packet, INetHandler handler, Operation<Void> original) {
        if (!(handler instanceof NetHandlerPlayClient)) {
            original.call(packet, handler);
            return;
        }

        ReplayRecorder.beginDispatch(packet);
        boolean applied = false;
        try {
            original.call(packet, handler);
            applied = true;
        } finally {
            ReplayRecorder.endDispatch(applied);
        }
    }

    @Inject(
        method = "scheduleOutboundPacket(Lnet/minecraft/network/Packet;"
            + "[Lio/netty/util/concurrent/GenericFutureListener;)V",
        at = @At("HEAD"))
    private void flashback$recordOutboundPacket(Packet packet, GenericFutureListener<?>[] listeners, CallbackInfo ci) {

        ReplayRecorder.recordOutbound(packet);
    }
}
