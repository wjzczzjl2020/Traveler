package com.traveler.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.traveler.TravelerMod;
import java.io.IOException;
import java.io.Reader;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

class TravelerBedrockAnimation {
    private final Map<String, Bone> bones;

    TravelerBedrockAnimation(ResourceManager resources, String file, String clip) {
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "animations/" + file);
        try (Reader reader = resources.openAsReader(location)) {
            JsonObject exportedBones = GsonHelper.parse(reader).getAsJsonObject("animations")
                    .getAsJsonObject(clip).getAsJsonObject("bones");
            bones = exportedBones.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                    entry -> new Bone(readTrack(entry.getValue().getAsJsonObject(), "rotation"),
                            readTrack(entry.getValue().getAsJsonObject(), "position"))));
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load traveler animation " + location, exception);
        }
    }

    float rootYaw(float tick) {
        return sample(bones.get("rig_root").rotation(), tick).y();
    }

    void apply(ModelPart part, String boneName, float tick, boolean mirrored) {
        part.resetPose();
        Bone bone = bones.get(boneName);
        Vector3f rotation = sample(bone.rotation(), tick);
        Vector3f position = sample(bone.position(), tick);
        float side = mirrored ? -1.0F : 1.0F;
        // Undo the Bedrock export mirror, then convert upward Y to ModelPart's downward Y.
        part.xRot += rotation.x() * Mth.DEG_TO_RAD;
        part.yRot -= rotation.y() * Mth.DEG_TO_RAD * side;
        part.zRot -= rotation.z() * Mth.DEG_TO_RAD * side;
        part.x -= position.x() * side;
        part.y -= position.y();
        part.z += position.z();
    }

    private static List<Keyframe> readTrack(JsonObject bone, String channel) {
        if (!bone.has(channel)) {
            return List.of(new Keyframe(0.0F, new Vector3f(), new Vector3f(), "linear"));
        }
        JsonElement value = bone.get(channel);
        if (value.isJsonArray()) {
            return List.of(readKeyframe(0.0F, value));
        }
        JsonObject track = value.getAsJsonObject();
        if (track.has("pre") || track.has("post") || track.has("vector")) {
            return List.of(readKeyframe(0.0F, track));
        }
        return track.entrySet().stream()
                .map(entry -> readKeyframe(Float.parseFloat(entry.getKey()) * 20.0F, entry.getValue()))
                .sorted(Comparator.comparingDouble(Keyframe::tick)).toList();
    }

    private static Keyframe readKeyframe(float tick, JsonElement value) {
        if (value.isJsonArray()) {
            Vector3f vector = readVector(value);
            return new Keyframe(tick, vector, new Vector3f(vector), "linear");
        }
        JsonObject keyframe = value.getAsJsonObject();
        JsonElement post = keyframe.has("post") ? keyframe.get("post")
                : keyframe.has("vector") ? keyframe.get("vector") : keyframe.get("pre");
        JsonElement pre = keyframe.has("pre") ? keyframe.get("pre") : post;
        return new Keyframe(tick, readVector(pre), readVector(post),
                GsonHelper.getAsString(keyframe, "lerp_mode", "linear"));
    }

    private static Vector3f readVector(JsonElement value) {
        JsonArray vector = value.getAsJsonArray();
        return new Vector3f(vector.get(0).getAsFloat(), vector.get(1).getAsFloat(), vector.get(2).getAsFloat());
    }

    private static Vector3f sample(List<Keyframe> track, float tick) {
        Keyframe previous = track.getFirst();
        if (tick < previous.tick()) {
            return new Vector3f(previous.pre());
        }
        for (int index = 1; index < track.size(); index++) {
            Keyframe next = track.get(index);
            if (tick < next.tick()) {
                float weight = Mth.clamp((tick - previous.tick()) / (next.tick() - previous.tick()), 0.0F, 1.0F);
                if ("catmullrom".equals(next.interpolation())) {
                    Vector3f before = track.get(Math.max(0, index - 2)).post();
                    Vector3f after = track.get(Math.min(track.size() - 1, index + 1)).pre();
                    return new Vector3f(
                            catmullRom(before.x(), previous.post().x(), next.pre().x(), after.x(), weight),
                            catmullRom(before.y(), previous.post().y(), next.pre().y(), after.y(), weight),
                            catmullRom(before.z(), previous.post().z(), next.pre().z(), after.z(), weight));
                }
                if ("step".equals(next.interpolation())) {
                    return new Vector3f(previous.post());
                }
                return new Vector3f(previous.post()).lerp(next.pre(), weight);
            }
            previous = next;
        }
        return new Vector3f(previous.post());
    }

    private static float catmullRom(float before, float start, float end, float after, float weight) {
        return 0.5F * (2.0F * start + (end - before) * weight
                + (2.0F * before - 5.0F * start + 4.0F * end - after) * weight * weight
                + (3.0F * start - before - 3.0F * end + after) * weight * weight * weight);
    }

    private record Bone(List<Keyframe> rotation, List<Keyframe> position) {
    }

    private record Keyframe(float tick, Vector3f pre, Vector3f post, String interpolation) {
    }
}
