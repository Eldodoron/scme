package com.eldodoron.scme.api;

import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaColorUtil;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Optional;

/**
 * Immutable per-field visual override bundle for an arena's in-world border.
 * <p>
 * Empty fields fall back to the structure profile or client global configuration.
 * Client-side accessibility overrides (e.g. {@code global_border_style = OFF}) are
 * always respected regardless of server-synced visuals.
 */
public record ArenaVisuals(
        Optional<ArenaBorderStyle> borderStyle,
        Optional<String> borderColor,
        Optional<Float> borderAlpha
) {
    public static final ArenaVisuals EMPTY = new ArenaVisuals(Optional.empty(), Optional.empty(), Optional.empty());

    private static final Codec<ArenaBorderStyle> BORDER_STYLE_CODEC = Codec.STRING.comapFlatMap(
            raw -> {
                ArenaBorderStyle parsed = ArenaBorderStyle.fromString(raw, null);
                return parsed != null
                        ? DataResult.success(parsed)
                        : DataResult.error(() -> "Unknown ArenaBorderStyle: " + raw);
            },
            ArenaBorderStyle::id
    );

    public static final Codec<ArenaVisuals> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BORDER_STYLE_CODEC.optionalFieldOf("border_style").forGetter(ArenaVisuals::borderStyle),
            Codec.STRING.optionalFieldOf("border_color").forGetter(ArenaVisuals::borderColor),
            Codec.FLOAT.optionalFieldOf("border_alpha").forGetter(ArenaVisuals::borderAlpha)
    ).apply(instance, ArenaVisuals::new));

    public ArenaVisuals {
        borderStyle = borderStyle == null ? Optional.empty() : borderStyle;
        if (borderColor == null || borderColor.isEmpty()) {
            borderColor = Optional.empty();
        } else {
            String trimmed = borderColor.get().trim();
            if (trimmed.isEmpty()) {
                borderColor = Optional.empty();
            } else {
                // Keep valid hex normalized if possible, capped to 16 chars
                int parsed = ArenaColorUtil.parseColor(trimmed, -1);
                borderColor = Optional.of(parsed >= 0 ? ArenaColorUtil.formatHex(parsed) : trimmed.substring(0, Math.min(trimmed.length(), 16)));
            }
        }
        if (borderAlpha == null || borderAlpha.isEmpty()) {
            borderAlpha = Optional.empty();
        } else {
            float clamped = Math.clamp(borderAlpha.get(), 0.0f, 1.0f);
            borderAlpha = Optional.of(clamped);
        }
    }

    public static ArenaVisuals of(ArenaBorderStyle style, String color, Float alpha) {
        return new ArenaVisuals(
                Optional.ofNullable(style),
                color != null && !color.isBlank() ? Optional.of(color) : Optional.empty(),
                Optional.ofNullable(alpha)
        );
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        Builder b = new Builder();
        borderStyle.ifPresent(b::borderStyle);
        borderColor.ifPresent(b::borderColor);
        borderAlpha.ifPresent(b::borderAlpha);
        return b;
    }

    public boolean isEmpty() {
        return borderStyle.isEmpty() && borderColor.isEmpty() && borderAlpha.isEmpty();
    }

    /**
     * Merges this visual override over a lower-precedence fallback.
     */
    public ArenaVisuals mergeOver(ArenaVisuals fallback) {
        if (fallback == null || fallback.isEmpty()) {
            return this;
        }
        if (this.isEmpty()) {
            return fallback;
        }
        return new ArenaVisuals(
                borderStyle.isPresent() ? borderStyle : fallback.borderStyle,
                borderColor.isPresent() ? borderColor : fallback.borderColor,
                borderAlpha.isPresent() ? borderAlpha : fallback.borderAlpha
        );
    }

    // JavaBean getters for Rhino / KubeJS & Java interop
    public Optional<ArenaBorderStyle> getBorderStyle() {
        return borderStyle;
    }

    public Optional<String> getBorderColor() {
        return borderColor;
    }

    public Optional<Float> getBorderAlpha() {
        return borderAlpha;
    }

    public static final class Builder {
        private ArenaBorderStyle borderStyle;
        private String borderColor;
        private Float borderAlpha;

        private Builder() {
        }

        public Builder borderStyle(ArenaBorderStyle style) {
            this.borderStyle = style;
            return this;
        }

        public Builder borderColor(String color) {
            this.borderColor = color;
            return this;
        }

        public Builder borderAlpha(float alpha) {
            this.borderAlpha = alpha;
            return this;
        }

        public ArenaVisuals build() {
            if (borderStyle == null && (borderColor == null || borderColor.isBlank()) && borderAlpha == null) {
                return EMPTY;
            }
            return ArenaVisuals.of(borderStyle, borderColor, borderAlpha);
        }
    }
}
