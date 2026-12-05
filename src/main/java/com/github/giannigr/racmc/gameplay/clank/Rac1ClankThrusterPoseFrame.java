package com.github.giannigr.racmc.gameplay.clank;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Optional S2C facts for class-0 sequence 0x26 only; no authority or original asset data. */
public record Rac1ClankThrusterPoseFrame(UUID actor,long epoch,long actionSerial,long tick,
                                       int sourceStep,float key,float blend) implements CustomPacketPayload {
    public static final int BYTES=52;
    public static final Type<Rac1ClankThrusterPoseFrame> TYPE=new Type<>(
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID,"clank_thruster_pose"));
    public static final StreamCodec<RegistryFriendlyByteBuf,Rac1ClankThrusterPoseFrame> CODEC=StreamCodec.of(
            (out,value)->value.write(out),Rac1ClankThrusterPoseFrame::read);

    public Rac1ClankThrusterPoseFrame {
        if(actor==null||epoch<0||actionSerial<=0||tick<0||sourceStep<0||sourceStep>120
                ||!Float.isFinite(key)||!Float.isFinite(blend)||blend<0||blend>1
                ||(key==-1?blend!=0:key<0||key>=14||(blend<1&&key!=0)))
            throw new IllegalArgumentException("Invalid Thruster pose checkpoint");
    }

    public boolean active(){return key>=0;}
    @Override public Type<Rac1ClankThrusterPoseFrame> type(){return TYPE;}

    private void write(RegistryFriendlyByteBuf out) {
        out.writeUUID(actor);out.writeLong(epoch);out.writeLong(actionSerial);out.writeLong(tick);
        out.writeInt(sourceStep);out.writeFloat(key);out.writeFloat(blend);
    }

    private static Rac1ClankThrusterPoseFrame read(RegistryFriendlyByteBuf in) {
        if(in.readableBytes()!=BYTES)throw new IllegalArgumentException("Wrong Thruster pose checkpoint length");
        return new Rac1ClankThrusterPoseFrame(in.readUUID(),in.readLong(),in.readLong(),in.readLong(),
                in.readInt(),in.readFloat(),in.readFloat());
    }
}
