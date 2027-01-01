package ru.lavafrai.svocraft.voice.mixin;

import de.maxhenkel.voicechat.voice.common.MicPacket;
import net.minecraft.network.FriendlyByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.lavafrai.svocraft.voice.Channel;
import ru.lavafrai.svocraft.voice.RadioFrame;

/**
 * An optional extension inside the same SVC datagram, never a separate, racing key-state packet.
 * Plain proximity bytes are untouched. A reader without this extension sees only an empty stop,
 * so radio speech cannot accidentally play as proximity audio.
 */
@Mixin(value = MicPacket.class, remap = false)
abstract class MicPacketMixin implements RadioFrame.Tagged {
    @Unique private static final int svovoice$magic = 0x5356;
    @Unique private RadioFrame svovoice$radio;

    @Override public RadioFrame svovoice$frame() { return svovoice$radio; }
    @Override public void svovoice$frame(RadioFrame frame) { svovoice$radio = frame; }

    @Inject(method = "toBytes", at = @At("HEAD"), cancellable = true)
    private void svovoice$write(FriendlyByteBuf buf, CallbackInfo ci) {
        if (svovoice$radio == null) return;
        var packet = (MicPacket) (Object) this;
        buf.writeVarInt(0);
        buf.writeLong(packet.getSequenceNumber());
        buf.writeBoolean(false);
        buf.writeShort(svovoice$magic);
        buf.writeByte(svovoice$radio.channel().code);
        buf.writeLong(svovoice$radio.session());
        buf.writeByteArray(packet.getData());
        ci.cancel();
    }

    @Inject(method = "fromBytes(Lnet/minecraft/network/FriendlyByteBuf;)Lde/maxhenkel/voicechat/voice/common/MicPacket;",
            at = @At("RETURN"))
    private void svovoice$read(FriendlyByteBuf buf, CallbackInfoReturnable<MicPacket> cir) {
        var packet = cir.getReturnValue();
        if (packet.getData().length != 0 || packet.isWhispering() || buf.readableBytes() < 12
                || buf.readUnsignedShort() != svovoice$magic) return;
        var frame = new RadioFrame(Channel.radio(buf.readUnsignedByte()), buf.readLong());
        var data = buf.readByteArray(1275); // SVC's own maximum Opus frame size.
        if (buf.isReadable()) return;
        frame.attach(packet);
        packet.setData(data);
    }
}
