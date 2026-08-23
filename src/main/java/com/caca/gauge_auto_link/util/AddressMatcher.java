package com.caca.gauge_auto_link.util;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 包裹地址与配方关键词的两级匹配打分：
 * 主分 = 种类路径/显示名的最长公共子串分（跨配方族比较用）；
 * 全分 = 主分 + 产物名/注册名/颜色词分（同配方族内比较用，如"染色机-黄色"靠产物颜色"黄色"赢"染色机-白色"）。
 * 关键词去重；≥2 字公共子串才计；覆盖正向、反向与部分重叠。主分 0 = 与配方族无关。 */
public final class AddressMatcher {
    private AddressMatcher() {}

    /** 地址对某配方的两级匹配分数（主分 / 全分） */
    public record Score(int main, int full) {}

    public static Score score(String address, ResourceLocation type, String title, ItemStack output) {
        String lower = address.toLowerCase(Locale.ROOT);
        int main = keywordScore(lower, type.getPath()) + keywordScore(lower, title);
        Set<String> extraKeywords = new HashSet<>(List.of(
                output.getHoverName().getString(),
                BuiltInRegistries.ITEM.getKey(output.getItem()).toString()));
        // 染色产物：加入颜色词（英文名 + 当前语言显示名），地址如"红色-羊毛" / "red-wool" 可命中
        DyeColor color = DyeColor.getColor(output);
        if (color != null) {
            extraKeywords.add(color.getName());
            extraKeywords.add(Component.translatable("color.minecraft." + color.getName()).getString());
        }
        int full = main;
        for (String keyword : extraKeywords)
            full += keywordScore(lower, keyword);
        return new Score(main, full);
    }

    /** 单个关键词与地址的最长公共子串长度（忽略大小写，≥2 字才计） */
    private static int keywordScore(String lower, String keyword) {
        return commonSubstringLength(lower, keyword.toLowerCase(Locale.ROOT));
    }

    /** 地址与关键词的最长公共子串长度（≥2 字才计，如"染色机-黄色"与"黄色铆接机车铁块"共享"黄色"=2）；
     * 以较短串的 ≥2 字子串去较长串中查找（从长到短，首个命中即最长），两串都很短，开销可忽略。 */
    private static int commonSubstringLength(String a, String b) {
        String shorter = a.length() <= b.length() ? a : b;
        String longer = a.length() <= b.length() ? b : a;
        for (int len = shorter.length(); len >= 2; len--)
            for (int start = 0; start + len <= shorter.length(); start++)
                if (longer.contains(shorter.substring(start, start + len)))
                    return len;
        return 0;
    }
}
