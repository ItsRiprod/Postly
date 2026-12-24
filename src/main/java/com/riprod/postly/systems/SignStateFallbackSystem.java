package com.riprod.postly.systems;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.HierarchyScope;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.riprod.postly.components.SignText;
import com.riprod.postly.sign.SignSymbol;

import org.joml.Vector3i;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.concurrent.TimeUnit;

public class SignStateFallbackSystem extends RefSystem<ChunkStore> {

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final String STATE_MARKER = "_State_Definitions_" + SignSymbol.STATE_PREFIX;
    private static final int KEEP_BLOCK_ENTITY = SetBlockSettings.NO_UPDATE_STATE
        | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;

    @Nonnull
    private final Query<ChunkStore> query = Query.and(SignText.getComponentType(), BlockModule.BlockStateInfo.getComponentType());

    @Nullable
    private volatile Boolean signStatesLoaded;

    @Nonnull
    @Override
    public Query<ChunkStore> getQuery() {
        return query;
    }

    @Nonnull
    @Override
    public HierarchyScope getHierarchyScope() {
        return HierarchyScope.ALL;
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commandBuffer) {
        final var info = store.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (info == null) return;

        final var blocks = store.getComponent(info.getSectionRef(), BlockSection.getComponentType());
        if (blocks == null) return;

        final var blockType = BlockType.getAssetMap().getAsset(blocks.get(info.getIndex()));
        if (blockType == null || !blockType.isUnknown()) return;

        final var defaultType = defaultTypeOf(blockType);
        if (defaultType == null) return;

        if (!areSignStatesLoaded()) {
            LOGGER.atWarning().atMostEvery(1, TimeUnit.MINUTES).log(
                "No sign states are loaded, leaving blocks with missing sign states untouched");
            return;
        }

        store.getExternalData().getWorld().execute(() -> revert(store, ref, blockType, defaultType));
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commandBuffer) {
    }

    private static void revert(@Nonnull Store<ChunkStore> store, @Nonnull Ref<ChunkStore> ref, @Nonnull BlockType missingType, @Nonnull BlockType defaultType) {
        if (!ref.isValid()) return;

        final var info = store.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (info == null) return;

        final var sectionRef = info.getSectionRef();
        final var blocks = store.getComponent(sectionRef, BlockSection.getComponentType());
        final var chunkGrid = ChunkGrid.getParentChunkGrid(store, sectionRef);
        final var position = new Vector3i();
        if (blocks == null || chunkGrid == null || !info.fillWorldPos(store, position)) {
            LOGGER.atWarning().log("Could not revert missing sign state %s, its section is incomplete", missingType.getId());
            return;
        }

        BlockOperations.setBlock(chunkGrid, sectionRef, position.x, position.y, position.z,
            BlockType.getAssetMap().getIndex(defaultType.getId()), defaultType,
            blocks.getRotationIndex(info.getIndex()), FillerBlockUtil.NO_FILLER, KEEP_BLOCK_ENTITY);

        LOGGER.atInfo().log("Reverted missing sign state %s at %s, %s, %s",
            missingType.getId(), position.x, position.y, position.z);
    }

    @Nullable
    private static BlockType defaultTypeOf(@Nonnull BlockType missingType) {
        final var markerIndex = missingType.getId().indexOf(STATE_MARKER);
        if (markerIndex < 1) return null;

        final var defaultType = BlockType.getAssetMap().getAsset(missingType.getId().substring(1, markerIndex));
        return defaultType == null || defaultType.isUnknown() ? null : defaultType;
    }

    private boolean areSignStatesLoaded() {
        var loaded = signStatesLoaded;
        if (loaded == null) {
            loaded = BlockType.getAssetMap().getAssetMap().values().stream()
                .anyMatch(blockType -> !blockType.isUnknown() && blockType.getId().contains(STATE_MARKER));
            signStatesLoaded = loaded;
        }
        return loaded;
    }
}
