package com.caca.gauge_auto_link.jei;

import com.caca.gauge_auto_link.Gauge_auto_link;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * JEI 运行时入口。JEI 加载时 JEI 会实例化本类并调用 {@link #onRuntimeAvailable}。
 * 未安装 JEI 时本类不会被加载。
 */
@JeiPlugin
public class GaugeAutoLinkJeiPlugin implements IModPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("gauge_auto_link");
    private static IJeiRuntime runtime;

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(Gauge_auto_link.MODID, "jei_plugin");
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    /**
     * 打开物品的 JEI 合成配方列表（等价于对物品按 R 键），并把配方详情输出到日志。
     * 物品没有任何可见配方时不打开。
     */
    public static void openRecipes(ItemStack stack) {
        IJeiRuntime jei = runtime;
        if (jei == null)
            return;
        jei.getIngredientManager().createTypedIngredient(
                jei.getIngredientManager().getIngredientType(stack), stack, false).ifPresent(typed -> {
            IFocus<?> focus = jei.getJeiHelpers().getFocusFactory()
                    .createFocus(RecipeIngredientRole.OUTPUT, typed);
            List<IRecipeCategory<?>> categories = jei.getRecipeManager()
                    .createRecipeCategoryLookup()
                    .limitFocus(List.of(focus))
                    .get()
                    .toList();
            if (categories.isEmpty()) {
                LOGGER.debug("gauge_auto_link: no JEI recipe found for {}", stack.getHoverName().getString());
            } else {
                LOGGER.debug("gauge_auto_link: opening JEI recipes for {}", stack.getHoverName().getString());
                jei.getRecipesGui().show(List.of(focus));
            }
        });
    }

    /**
     * 惰性流：产出该物品的所有 JEI 配方（按 JEI 顺序）的 INPUT 槽列表（每槽候选物品集，tag 槽展开为成员物品），
     * 已按槽内容去重（同一 tag 展开集相同的多个槽合并为一个原料名额）。
     * tag 信息类别（如 minecraft:tag_recipes/item）不是真正的合成配方，已排除。
     * 每条配方的原料解析仅在流被消费时执行（短路求值）。
     * 空流 = 无配方或 JEI 未就绪。
     */
    public static Stream<List<Set<Item>>> getRecipeInputStream(ItemStack output) {
        IJeiRuntime jei = runtime;
        if (jei == null)
            return Stream.empty();
        return jei.getIngredientManager().createTypedIngredient(
                jei.getIngredientManager().getIngredientType(output), output, false)
                .stream()
                .flatMap(typed -> {
                    IFocus<?> focus = jei.getJeiHelpers().getFocusFactory()
                            .createFocus(RecipeIngredientRole.OUTPUT, typed);
                    return jei.getRecipeManager()
                            .createRecipeCategoryLookup()
                            .limitFocus(List.of(focus))
                            .get()
                            .filter(category -> !isTagInfoCategory(category))
                            .flatMap(category -> {
                                @SuppressWarnings("unchecked")
                                Stream<Object> recipeStream = (Stream<Object>) (Stream<?>) jei.getRecipeManager()
                                        .createRecipeLookup((mezz.jei.api.recipe.RecipeType<Object>) category.getRecipeType())
                                        .limitFocus(List.of(focus))
                                        .get();
                                return recipeStream.map(recipe -> {
                                    List<Set<Item>> slots = collectSlots(recipe);
                                    // 槽间去重：同 tag 展开集相同的槽只保留一个原料名额
                                    List<Set<Item>> deduped = new ArrayList<>();
                                    Set<Set<Item>> seen = new HashSet<>();
                                    for (Set<Item> slot : slots)
                                        if (seen.add(slot))
                                            deduped.add(slot);
                                    int rawItems = slots.stream()
                                            .mapToInt(Set::size)
                                            .sum();
                                    LOGGER.debug("gauge_auto_link: recipe raw slots {} ({} items total)",
                                            describeSlots(slots), rawItems);
                                    LOGGER.debug("gauge_auto_link: recipe deduped slots {} ({} slots)",
                                            describeSlots(deduped), deduped.size());
                                    return deduped;
                                });
                            })
                            .filter(slots -> !slots.isEmpty());
                });
    }

    /** 收集配方的 INPUT 槽列表。JEI 的原版类别 recipe 是 RecipeHolder 包装，需先解包。
     * 非 MC Recipe 的自定义配方对象（如信息类）返回空列表，其配方不参与自动连接。 */
    private static List<Set<Item>> collectSlots(Object recipe) {
        Object value = recipe instanceof RecipeHolder<?> holder
                ? holder.value()
                : recipe;
        List<Set<Item>> slots = new ArrayList<>();
        if (value instanceof Recipe<?> mcRecipe)
            for (Ingredient ingredient : mcRecipe.getIngredients()) {
                Set<Item> slot = new HashSet<>();
                for (ItemStack stack : ingredient.getItems())
                    slot.add(stack.getItem());
                if (!slot.isEmpty())
                    slots.add(slot);
            }
        return slots;
    }

    /** 槽列表日志描述：每个槽展开为物品显示名列表 */
    private static List<String> describeSlots(List<Set<Item>> slots) {
        return slots.stream()
                .map(slot -> slot.stream()
                        .map(item -> new ItemStack(item).getHoverName().getString())
                        .toList()
                        .toString())
                .toList();
    }

    /** JEI 的 tag 信息类别（如 minecraft:tag_recipes/item、minecraft:tag_recipes/block）不是真正的合成配方 */
    private static boolean isTagInfoCategory(IRecipeCategory<?> category) {
        return category.getRecipeType()
                .getUid()
                .getPath()
                .startsWith("tag_recipes/");
    }
}
