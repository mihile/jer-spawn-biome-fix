package io.github.jerfix;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Mod(JerSpawnBiomeFix.MOD_ID)
public class JerSpawnBiomeFix {
    public static final String MOD_ID = "jer_spawn_biome_fix";
    private static final Logger LOGGER = LogManager.getLogger(MOD_ID);
    private static final String ANY_BIOME = "jer.any";
    private static final String UNKNOWN_BIOME = "jer.unknown";
    private static final String BIOME_PREFIX = "biome.";
    private static final int MAX_PENDING_REFRESH_TICKS = 400;

    private boolean pendingRefresh;
    private int pendingTicks;
    private String pendingReason;
    private ClientLevel refreshedLevel;

    public JerSpawnBiomeFix() {
        NeoForge.EVENT_BUS.addListener(this::onLevelLoad);
        NeoForge.EVENT_BUS.addListener(this::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        LOGGER.info("[JER Spawn Biome Fix] Loaded");
    }

    private void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel().isClientSide()) {
            requestRefresh("client level load");
        }
    }

    private void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            refreshedLevel = null;
            pendingRefresh = false;
            pendingTicks = 0;
        }
    }

    private void onClientTick(ClientTickEvent.Post event) {
        if (pendingRefresh) {
            tryRefresh();
        }
    }

    private void requestRefresh(String reason) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level == refreshedLevel) {
            return;
        }
        pendingRefresh = true;
        pendingTicks = MAX_PENDING_REFRESH_TICKS;
        pendingReason = reason;
        LOGGER.info("[JER Spawn Biome Fix] Queued mob biome refresh for {}", reason);
    }

    private void tryRefresh() {
        if (!isReady()) {
            pendingTicks--;
            if (pendingTicks <= 0) {
                LOGGER.warn("[JER Spawn Biome Fix] Timed out waiting for JER, JEI, and biome spawn data after {}", pendingReason);
                pendingRefresh = false;
            }
            return;
        }

        try {
            RefreshResult result = refreshMobEntries();
            refreshedLevel = Minecraft.getInstance().level;
            pendingRefresh = false;
            pendingTicks = 0;
            LOGGER.info("[JER Spawn Biome Fix] Refreshed {} JER mob entries; {} entries received biome data", result.totalEntries(), result.updatedEntries());
        } catch (ReflectiveOperationException | RuntimeException e) {
            pendingRefresh = false;
            LOGGER.warn("[JER Spawn Biome Fix] Failed to refresh JER mob spawn biomes", e);
        }
    }

    private boolean isReady() {
        return Minecraft.getInstance().level != null
                && getBiomeRegistry().isPresent()
                && hasMobSpawnData()
                && getJeiRuntime().isPresent()
                && getMobEntries().isPresent();
    }

    private RefreshResult refreshMobEntries() throws ReflectiveOperationException {
        List<?> mobEntries = getMobEntries().orElseThrow();
        Field biomesField = Class.forName("jeresources.entry.MobEntry").getDeclaredField("biomes");
        biomesField.setAccessible(true);

        int updated = 0;
        for (Object mobEntry : mobEntries) {
            LivingEntity entity = getMobEntity(mobEntry);
            List<String> biomes = normalizeBiomes(getSpawnBiomes(entity.getType()));
            biomesField.set(mobEntry, biomes);
            if (!biomes.equals(List.of(UNKNOWN_BIOME))) {
                updated++;
            }
            EntityType<?> entityType = entity.getType();
            LOGGER.debug("[JER Spawn Biome Fix] Entity {} -> {} biomes detected", BuiltInRegistries.ENTITY_TYPE.getKey(entityType), biomes.size());
        }

        return new RefreshResult(mobEntries, mobEntries.size(), updated);
    }

    private LivingEntity getMobEntity(Object mobEntry) throws ReflectiveOperationException {
        Method getEntity = mobEntry.getClass().getMethod("getEntity");
        return (LivingEntity) getEntity.invoke(mobEntry);
    }

    private Optional<List<?>> getMobEntries() {
        try {
            Class<?> mobRegistryClass = Class.forName("jeresources.registry.MobRegistry");
            Object registry = mobRegistryClass.getMethod("getInstance").invoke(null);
            Object mobs = mobRegistryClass.getMethod("getMobs").invoke(registry);
            if (mobs instanceof List<?> mobEntries) {
                return Optional.of(mobEntries);
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return Optional.empty();
    }

    private Optional<Object> getJeiRuntime() {
        try {
            Field runtimeField = Class.forName("jeresources.jei.JEIConfig").getDeclaredField("jeiRuntime");
            runtimeField.setAccessible(true);
            return Optional.ofNullable(runtimeField.get(null));
        } catch (ReflectiveOperationException ignored) {
            return Optional.empty();
        }
    }

    private Optional<Registry<Biome>> getBiomeRegistry() {
        Minecraft minecraft = Minecraft.getInstance();
        MinecraftServer server = minecraft.getSingleplayerServer();
        if (server != null) {
            return Optional.of(server.registryAccess().registryOrThrow(Registries.BIOME));
        }
        ClientLevel level = minecraft.level;
        if (level == null) {
            return Optional.empty();
        }
        return Optional.of(level.registryAccess().registryOrThrow(Registries.BIOME));
    }

    private boolean hasMobSpawnData() {
        return getBiomeRegistry()
                .map(registry -> registry.holders().anyMatch(holder -> {
                    MobSpawnSettings settings = holder.value().getMobSettings();
                    for (MobCategory category : MobCategory.values()) {
                        if (!settings.getMobs(category).unwrap().isEmpty()) {
                            return true;
                        }
                    }
                    return false;
                }))
                .orElse(false);
    }

    private List<String> getSpawnBiomes(EntityType<?> entityType) {
        Registry<Biome> registry = getBiomeRegistry().orElseThrow();
        List<Holder.Reference<Biome>> allBiomes = registry.holders().toList();
        List<String> spawnBiomes = new ArrayList<>();

        for (Holder.Reference<Biome> biomeHolder : allBiomes) {
            if (canSpawnInBiome(entityType, biomeHolder.value())) {
                spawnBiomes.add(getTranslationKey(biomeHolder));
            }
        }

        spawnBiomes = spawnBiomes.stream().distinct().sorted().toList();
        if (!spawnBiomes.isEmpty() && spawnBiomes.size() == allBiomes.size()) {
            return List.of(ANY_BIOME);
        }
        return spawnBiomes;
    }

    private boolean canSpawnInBiome(EntityType<?> entityType, Biome biome) {
        MobSpawnSettings mobSettings = biome.getMobSettings();
        for (MobCategory category : MobCategory.values()) {
            boolean matchesCategory = mobSettings.getMobs(category).unwrap().stream()
                    .map(spawnerData -> spawnerData.type)
                    .anyMatch(entityType::equals);
            if (matchesCategory) {
                return true;
            }
        }
        return false;
    }

    private String getTranslationKey(Holder.Reference<Biome> biomeHolder) {
        Optional<ResourceKey<Biome>> key = biomeHolder.unwrapKey();
        return key.map(biomeKey -> BIOME_PREFIX + biomeKey.location().toLanguageKey())
                .orElseGet(() -> biomeHolder.value().toString());
    }

    private List<String> normalizeBiomes(List<String> biomes) {
        if (biomes.isEmpty()) {
            return List.of(UNKNOWN_BIOME);
        }
        return biomes;
    }

    private record RefreshResult(List<?> mobEntries, int totalEntries, int updatedEntries) {}
}
