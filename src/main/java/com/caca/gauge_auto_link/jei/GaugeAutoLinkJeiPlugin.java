package com.caca.gauge_auto_link.jei;

import com.caca.gauge_auto_link.Gauge_auto_link;
import com.simibubi.create.content.processing.recipe.ProcessingRecipe;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.RegistryAccess;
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
import java.util.Optional;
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
     * 一条 JEI 配方输入信息：配方种类（JEI 类别 uid，如 minecraft:crafting / create:crushing）、
     * 类别当前语言下的显示名（如 合成 / 粉碎）、单次产物数量（create 配方取第一个结果原始 count，不考虑概率）、
     * 去重后的输入槽列表与每个槽的需求份数（同槽出现几次，如 3 铁锭槽 → 3）。
     */
    public record RecipeInputInfo(ResourceLocation recipeType, String title, int outputCount,
                                  List<Set<Item>> slots, List<Integer> slotCounts) {
    }

    /**
     * 惰性流：产出该物品的所有 JEI 配方（按 JEI 顺序）的输入信息，tag 槽展开为成员物品，
     * 已按槽内容去重（同一 tag 展开集相同的多个槽合并为一个原料名额）。
     * tag 信息类别（如 minecraft:tag_recipes/item）不是真正的合成配方，已排除。
     * 每条配方的原料解析仅在流被消费时执行（短路求值）。
     * 空流 = 无配方或 JEI 未就绪。
     */
    public static Stream<RecipeInputInfo> getRecipeInputStream(ItemStack output) {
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
                                ResourceLocation recipeType = category.getRecipeType().getUid();
                                @SuppressWarnings("unchecked")
                                Stream<Object> recipeStream = (Stream<Object>) (Stream<?>) jei.getRecipeManager()
                                        .createRecipeLookup((mezz.jei.api.recipe.RecipeType<Object>) category.getRecipeType())
                                        .limitFocus(List.of(focus))
                                        .get();
                                String title = category.getTitle().getString();
                                return recipeStream.map(recipe -> {
                                    List<Set<Item>> slots = collectSlots(recipe, category);
                                    // 槽间去重：同 tag 展开集相同的槽只保留一个原料名额，并统计每个槽的需求份数
                                    List<Set<Item>> deduped = new ArrayList<>();
                                    List<Integer> slotCounts = new ArrayList<>();
                                    for (Set<Item> slot : slots) {
                                        int idx = deduped.indexOf(slot);
                                        if (idx == -1) {
                                            deduped.add(slot);
                                            slotCounts.add(1);
                                        } else {
                                            slotCounts.set(idx, slotCounts.get(idx) + 1);
                                        }
                                    }
                                    LOGGER.debug("gauge_auto_link: recipe deduped slots {} ({} slots)",
                                            describeSlots(deduped), deduped.size());
                                    return new RecipeInputInfo(recipeType, title,
                                            collectOutputCount(recipe), deduped, slotCounts);
                                });
                            })
                            .filter(info -> !info.slots().isEmpty());
                });
    }

    /** 收集配方的 INPUT 槽列表。JEI 的原版类别 recipe 是 RecipeHolder 包装，需先解包。
     * 优先 MC getIngredients；为空（如 create 序列装配）时回退到 JEI layout 提取，所见即所得。
     * 两者都取不到则返回空列表，该配方不参与自动连接。 */
    private static List<Set<Item>> collectSlots(Object recipe, IRecipeCategory<?> category) {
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
        if (!slots.isEmpty())
            return slots;
        return collectSlotsFromLayout(recipe, category);
    }

    /** 兜底：getIngredients 为空的配方（如 create 序列装配）用 JEI layout 提取 INPUT 槽，
     * 与 JEI 界面显示一致（tag 槽展开为候选集），自动排除催化剂/输出/装饰槽。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<Set<Item>> collectSlotsFromLayout(Object recipe, IRecipeCategory<?> category) {
        IJeiRuntime jei = runtime;
        if (jei == null)
            return List.of();
        try {
            Optional<IRecipeLayoutDrawable<Object>> drawable = jei.getRecipeManager()
                    .createRecipeLayoutDrawable((IRecipeCategory) category, recipe,
                            jei.getJeiHelpers().getFocusFactory().getEmptyFocusGroup());
            if (drawable.isEmpty())
                return List.of();
            List<Set<Item>> slots = new ArrayList<>();
            for (IRecipeSlotView slotView : drawable.get().getRecipeSlotsView()
                    .getSlotViews(RecipeIngredientRole.INPUT)) {
                Set<Item> slot = new HashSet<>();
                for (ITypedIngredient<?> typed : slotView.getAllIngredients().toList()) {
                    if (typed.getType() != VanillaTypes.ITEM_STACK)
                        continue;
                    if (typed.getIngredient() instanceof ItemStack stack)
                        slot.add(stack.getItem());
                }
                if (!slot.isEmpty())
                    slots.add(slot);
            }
            return slots;
        } catch (Exception e) {
            LOGGER.debug("gauge_auto_link: JEI layout extraction failed for {}", recipe, e);
            return List.of();
        }
    }

    /** 配方单次产物数量：create 配方取第一个结果的原始 count（不考虑概率），MC 配方取结果 count */
    private static int collectOutputCount(Object recipe) {
        Object value = recipe instanceof RecipeHolder<?> holder ? holder.value() : recipe;
        if (value instanceof ProcessingRecipe<?, ?> processing) {
            if (processing.getRollableResults().isEmpty())
                return 1;
            return Math.max(1, processing.getRollableResults().getFirst().getStack().getCount());
        }
        if (value instanceof Recipe<?> mcRecipe)
            return Math.max(1, mcRecipe.getResultItem(RegistryAccess.EMPTY).getCount());
        return 1;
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
