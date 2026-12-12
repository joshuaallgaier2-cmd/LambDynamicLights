/*
 * Copyright © 2020 LambdAurora <email@lambdaurora.dev>
 *
 * This file is part of LambDynamicLights.
 *
 * Licensed under the Lambda License. For more information,
 * see the LICENSE file.
 */

package dev.lambdaurora.lambdynlights.resource.item;

import com.google.gson.JsonElement;
import com.mojang.serialization.DynamicOps;
import dev.lambdaurora.lambdynlights.LambDynLights;
import dev.lambdaurora.lambdynlights.LambDynLightsConstants;
import dev.lambdaurora.lambdynlights.api.item.ItemLightSource;
import dev.lambdaurora.lambdynlights.api.item.ItemLightSourceManager;
import dev.lambdaurora.lambdynlights.resource.LightSourceLoader;
import dev.lambdaurora.lambdynlights.resource.LoadedLightSourceResource;
import dev.yumi.commons.event.Event;
import dev.yumi.mc.core.api.YumiEvents;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Represents an item light sources manager.
 *
 * @author LambdAurora
 * @version 4.6.0
 * @since 1.3.0
 */
public final class ItemLightSources extends LightSourceLoader<ItemLightSource> implements ItemLightSourceManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("LambDynamicLights|ItemLightSources");

	private final Event<Identifier, OnRegister> onRegisterEvent = YumiEvents.EVENTS.create(OnRegister.class);

	public ItemLightSources(ApplicationPredicate applicationPredicate) {
		super(applicationPredicate);
	}

	@Override
	public Identifier id() {
		return RESOURCE_RELOADER_ID;
	}

	@Override
	public @Unmodifiable Collection<Identifier> dependencies() {
		return List.of();
	}

	@Override
	public Logger getLogger() {
		return LOGGER;
	}

	@Override
	public String getResourcePath() {
		return "item";
	}

	@Override
	protected void doApply(HolderLookup.Provider registryLookup, List<ItemLightSource> lightSources) {
		this.onRegisterEvent.invoker().onRegister(new RegisterContext() {
			@Override
			public HolderLookup.Provider registryLookup() {
				return registryLookup;
			}

			@Override
			public void register(ItemLightSource itemLightSource) {
				lightSources.add(itemLightSource);
			}
		});
	}

	@Override
	protected Optional<ItemLightSource> apply(DynamicOps<JsonElement> ops, LoadedLightSourceResource loadedData) {
		var loaded = ItemLightSource.CODEC.parse(ops, loadedData.data());

		if (!loadedData.silenceError() || LambDynLightsConstants.FORCE_LOG_ERRORS) {
			// Some files may choose to silence errors, especially if it's expected for some data to not always be present.
			// This should be used rarely to avoid issues.
			// Errors may be forced to be logged if the property "lambdynamiclights.resource.force_log_errors" is true
			// or if the environment is a development environment.
			loaded.ifError(error -> {
				LambDynLights.warn(LOGGER, "Failed to load item light source \"{}\" due to error: {}",
						loadedData.id(), error.message()
				);
			});
		}

		return loaded.result();
	}

	@Override
	public Event<Identifier, OnRegister> onRegisterEvent() {
		return this.onRegisterEvent;
	}

	@Override
	public int getLuminance(ItemStack stack, boolean submergedInWater) {
		boolean shouldCareAboutWater = submergedInWater && LambDynLights.get().config.getWaterSensitiveCheck().get();

		int luminance = 0;
		boolean matchedAny = false;

		for (var data : this.lightSources) {
			if (data.predicate().test(stack)) {
				matchedAny = true;

				if (shouldCareAboutWater && data.waterSensitive()) continue;

				luminance = Math.max(luminance, data.getLuminance(stack));
			}
		}

		if (!matchedAny) {
			luminance = getHeldBlockLuminance(stack);
		}

		return luminance;
	}

	/**
	 * {@return the luminance of the block represented by the given held item stack}
	 * <p>
	 * This is used as a fallback when no explicit item light source matches.
	 * The default block state is used as a baseline, then any item state component overrides
	 * are applied. State-dependent emitters are normalized so held items do not emit light
	 * when their emitting condition cannot apply to an item (e.g. sea pickles not waterlogged,
	 * campfires not lit).
	 *
	 * @param stack the item stack
	 */
	private static int getHeldBlockLuminance(ItemStack stack) {
		if (!(stack.getItem() instanceof BlockItem blockItem)) {
			// In case someone injects there.
			return dev.lambdaurora.lambdynlights.api.item.ItemLuminance.getHeldBlockStateLuminance(
					Block.byItem(stack.getItem()).defaultBlockState()
			);
		}

		var state = blockItem.getBlock().defaultBlockState();
		var component = stack.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY);

		if (!component.isEmpty()) {
			state = component.apply(state);
		}

		return dev.lambdaurora.lambdynlights.api.item.ItemLuminance.getHeldBlockStateLuminance(state);
	}
}
