package net.kztmc.mc.cinema.entity;

/**
 * How a mob is drawn in icons.
 * fit: scale, 1.0 = standard
 * yaw: degrees, 0 = front, 90 = side, positive faces left
 * pitch: vertical tilt in degrees
 * roll: tilt around the center of the icon in degrees
 * height: vertical shift in % of the icon height, positive is up
 */
public record IconStyle(float fit, float yaw, float pitch, float roll, float height) {
    public static final IconStyle DEFAULT = new IconStyle(1f, 20f, 0f, 0f, 0f);

    public static IconStyle of(float fit, float yaw, float pitch) {
        return new IconStyle(fit, yaw, pitch, 0f, 0f);
    }

    public static IconStyle of(float fit, float yaw, float pitch, float roll, float height) {
        return new IconStyle(fit, yaw, pitch, roll, height);
    }

    public static IconStyle fit(float fit) {
        return new IconStyle(fit, DEFAULT.yaw, DEFAULT.pitch, 0f, 0f);
    }

    public IconStyle withFit(float v) {
        return new IconStyle(v, yaw, pitch, roll, height);
    }

    public IconStyle withYaw(float v) {
        return new IconStyle(fit, v, pitch, roll, height);
    }

    public IconStyle withPitch(float v) {
        return new IconStyle(fit, yaw, v, roll, height);
    }

    public IconStyle withRoll(float v) {
        return new IconStyle(fit, yaw, pitch, v, height);
    }

    public IconStyle withHeight(float v) {
        return new IconStyle(fit, yaw, pitch, roll, v);
    }
}