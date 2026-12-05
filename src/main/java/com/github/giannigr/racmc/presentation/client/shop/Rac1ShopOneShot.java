package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import com.github.giannigr.racmc.games.rac1.asset.pda.Rac1PdaRemoteAudio.Role;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;

/** One buyer-owned, nonlooping transport instance. No broadcast or synthetic substitute. */
final class Rac1ShopOneShot extends AbstractSoundInstance implements TickableSoundInstance {
    private final Rac1PcmStream stream;
    private boolean stopped;
    Rac1ShopOneShot(Rac1AudioCatalog.Clip clip,Role role) {
        super(ResourceLocation.fromNamespaceAndPath("racmc",switch (role) {
            case CURSOR -> "shop_cursor_pcm";
            case DENIED -> "shop_denied_pcm";
            case PURCHASE -> "shop_purchase_pcm";
            default -> throw new IllegalArgumentException("Unsupported kiosk cue: "+role);
        }),SoundSource.PLAYERS,RandomSource.create(0));
        if (clip.cueId()!=68+role.slot() || clip.repeat() || clip.loopStart()!=-1)
            throw new IllegalArgumentException("Verified vendor one-shot required");
        stream=new Rac1PcmStream(clip.pcm(),clip.rate());
        volume=clip.gain(); pitch=1; looping=false; relative=true; attenuation=Attenuation.NONE;
    }
    @Override public void tick() {}
    @Override public boolean isStopped() { return stopped; }
    @Override public boolean canPlaySound() { return !stopped; }
    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        sound=new Sound(location,ConstantFloat.of(1),ConstantFloat.of(1),1,Sound.Type.FILE,true,false,32);
        return new WeighedSoundEvents(location,null);
    }
    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers,Sound selected,boolean loop) {
        return CompletableFuture.completedFuture(stream);
    }
    void close() { if (!stopped) { stopped=true; stream.close(); } }
}
