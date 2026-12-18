package tw.particledrone;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.TrailParticleOption;
import net.minecraft.world.phys.Vec3;

/**
 * 發光點的粒子選擇。
 * dust：壽命隨機（會有殘影），大小可調。
 * trail：壽命固定（life ticks）、不會移動、點較大——動畫用它才不會有殘影。
 */
public final class Fx {
    private Fx() {}

    public static ParticleOptions led(int rgb, float dustSize, boolean trail, double x, double y, double z, int life) {
        if (trail) return new TrailParticleOption(new Vec3(x, y, z), rgb, Math.max(1, life));
        return new DustParticleOptions(rgb, dustSize);
    }
}
