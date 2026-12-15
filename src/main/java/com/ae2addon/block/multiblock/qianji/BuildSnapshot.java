package com.ae2addon.block.multiblock.qianji;

import com.ae2addon.block.multiblock.city.CityPart;
import com.ae2addon.block.multiblock.city.CityTemplate.Kind;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.function.Supplier;

public record BuildSnapshot(int menuId, int target, Kind model, boolean active, boolean resume,
                            String status, String site, String progress, String note,
                            List<BuildSession.Material> rows) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(menuId).writeVarInt(target).writeEnum(model);
        buf.writeBoolean(active).writeBoolean(resume);
        buf.writeUtf(status).writeUtf(site).writeUtf(progress).writeUtf(note);
        buf.writeCollection(rows, (b, row) -> {
            b.writeEnum(row.part());
            b.writeVarInt(row.need()).writeVarLong(row.available());
        });
    }

    public static BuildSnapshot decode(FriendlyByteBuf buf) {
        return new BuildSnapshot(buf.readVarInt(), buf.readVarInt(), buf.readEnum(Kind.class), buf.readBoolean(), buf.readBoolean(),
                buf.readUtf(), buf.readUtf(),
                buf.readUtf(), buf.readUtf(), buf.readList(b -> new BuildSession.Material(
                        b.readEnum(CityPart.class), b.readVarInt(), b.readVarLong())));
    }

    public static void handle(BuildSnapshot packet, Supplier<NetworkEvent.Context> context) {
        var ctx = context.get();
        if (ctx.getDirection().getReceptionSide().isClient()) ctx.enqueueWork(() -> BuildScreen.receive(packet));
        ctx.setPacketHandled(true);
    }
}
