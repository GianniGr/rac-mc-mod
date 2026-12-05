package com.github.giannigr.racmc.gameplay.weapons.suckcannon;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Slime;

/** No entity NBT or identity crosses into storage. These snapshots can only become projectiles. */
public record SuckCannonMagazine(List<Creature> creatures) {
    public static final int CAPACITY = 5;
    public static final int GOLD_CAPACITY = 10;
    public static final SuckCannonMagazine EMPTY = new SuckCannonMagazine(List.of());
    public static final Codec<SuckCannonMagazine> CODEC =
            Creature.CODEC.listOf(0, GOLD_CAPACITY).xmap(SuckCannonMagazine::new, SuckCannonMagazine::creatures);
    public static final StreamCodec<ByteBuf, SuckCannonMagazine> STREAM_CODEC = StreamCodec.of(
            (buffer, magazine) -> {
                buffer.writeByte(magazine.size());
                for (Creature creature : magazine.creatures) buffer.writeByte(creature.ordinal());
            },
            buffer -> {
                int count = buffer.readUnsignedByte();
                if (count > GOLD_CAPACITY) throw new DecoderException("Invalid Suck Cannon magazine count");
                var creatures = new ArrayList<Creature>(count);
                for (int i = 0; i < count; i++) {
                    var creature = Creature.byIndex(buffer.readUnsignedByte());
                    if (creature == null) throw new DecoderException("Invalid Suck Cannon creature");
                    creatures.add(creature);
                }
                return new SuckCannonMagazine(creatures);
            });

    public enum Creature implements StringRepresentable {
        CHICKEN("chicken"), SILVERFISH("silverfish"), ENDERMITE("endermite"),
        SMALL_SLIME("small_slime"), RABBIT("rabbit"), BAT("bat");

        private static final Creature[] VALUES = values();
        static final Codec<Creature> CODEC = StringRepresentable.fromEnum(Creature::values);
        private final String serializedName;

        Creature(String serializedName) {
            this.serializedName = serializedName;
        }

        @Override public String getSerializedName() { return serializedName; }

        public static Creature byIndex(int index) {
            return index >= 0 && index < VALUES.length ? VALUES[index] : null;
        }

        public EntityType<? extends Mob> type() {
            return switch (this) {
                case CHICKEN -> EntityType.CHICKEN;
                case SILVERFISH -> EntityType.SILVERFISH;
                case ENDERMITE -> EntityType.ENDERMITE;
                case SMALL_SLIME -> EntityType.SLIME;
                case RABBIT -> EntityType.RABBIT;
                case BAT -> EntityType.BAT;
            };
        }

        static Optional<Creature> snapshot(Mob mob) {
            if (mob instanceof Slime slime && slime.getSize() != 1) return Optional.empty();
            for (Creature creature : VALUES) {
                if (mob.getType() == creature.type()) return Optional.of(creature);
            }
            return Optional.empty();
        }
    }

    public SuckCannonMagazine {
        creatures = List.copyOf(creatures);
        if (creatures.size() > GOLD_CAPACITY) throw new IllegalArgumentException("Suck Cannon magazine is full");
    }

    public int size() { return creatures.size(); }
    public boolean isEmpty() { return creatures.isEmpty(); }
    static int capacity(boolean gold) { return gold ? GOLD_CAPACITY : CAPACITY; }
    boolean canCapture(boolean gold) { return size() < capacity(gold); }

    SuckCannonMagazine capture(Creature creature, boolean gold) {
        if (!canCapture(gold)) throw new IllegalStateException("Suck Cannon has reached its capture limit");
        var next = new ArrayList<>(creatures);
        next.add(creature);
        return new SuckCannonMagazine(next);
    }

    SuckCannonMagazine spendFirst() {
        return new SuckCannonMagazine(creatures.subList(1, size()));
    }
}
