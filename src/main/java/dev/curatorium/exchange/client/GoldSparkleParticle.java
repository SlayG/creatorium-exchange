package dev.curatorium.exchange.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.SuspendedTownParticle;
import net.minecraft.core.particles.SimpleParticleType;

/** Behaves like the villager's happy sparkle, but gold and glowing in the dark. */
public class GoldSparkleParticle extends SuspendedTownParticle {
    GoldSparkleParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
        super(level, x, y, z, dx, dy, dz);
    }

    @Override
    protected int getLightColor(float partialTick) {
        return 0xF000F0;
    }

    public record Provider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z, double dx, double dy, double dz) {
            GoldSparkleParticle p = new GoldSparkleParticle(level, x, y, z, dx, dy, dz);
            p.pickSprite(sprites);
            p.setColor(1, 1, 1);
            return p;
        }
    }
}
