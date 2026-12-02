package dev.curatorium.exchange.market;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.Level;

/** A placed Exchange Terminal: where it is, what it's called, and its claim-wide range status. */
public final class TerminalInfo {
    /** Key used for listings/collections stored at no particular terminal ("lost &amp; found"). */
    public static final String ANYWHERE = "";

    public final String key;
    public final String dimension;
    public final BlockPos pos;
    public String name;
    public @Nullable UUID placer;
    /** Claim that paid for claim-wide range at this terminal, or null. Active while the terminal is still in it. */
    public @Nullable UUID claimWideFor;
    /** Admin mode (OP toggle): unbreakable, only OPs rename, free claim-wide range, OPs may list infinite stock. */
    public boolean admin;

    public TerminalInfo(String dimension, BlockPos pos, String name) {
        this.dimension = dimension;
        this.pos = pos.immutable();
        this.key = keyOf(dimension, pos);
        this.name = name;
    }

    public static String keyOf(String dimension, BlockPos pos) {
        return dimension + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    public static String keyOf(Level level, BlockPos pos) {
        return keyOf(level.dimension().location().toString(), pos);
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("Dimension", dimension);
        t.put("Pos", NbtUtils.writeBlockPos(pos));
        t.putString("Name", name);
        if (placer != null) t.putUUID("Placer", placer);
        if (claimWideFor != null) t.putUUID("ClaimWideFor", claimWideFor);
        if (admin) t.putBoolean("Admin", true);
        return t;
    }

    public static @Nullable TerminalInfo load(CompoundTag t) {
        int[] p = t.getIntArray("Pos");
        if (p.length != 3) return null;
        TerminalInfo info = new TerminalInfo(t.getString("Dimension"), new BlockPos(p[0], p[1], p[2]), t.getString("Name"));
        if (t.hasUUID("Placer")) info.placer = t.getUUID("Placer");
        if (t.hasUUID("ClaimWideFor")) info.claimWideFor = t.getUUID("ClaimWideFor");
        info.admin = t.getBoolean("Admin");
        return info;
    }
}
