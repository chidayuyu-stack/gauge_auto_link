package com.caca.gauge_auto_link;

final class DirectionIndicatorGeometry {
    private DirectionIndicatorGeometry() {
    }

    static Indicator project(double horizontal, double vertical, double forward,
                             int width, int height, double verticalFovDegrees, int margin) {
        double centerX = width / 2.0;
        double centerY = height / 2.0;
        double safeForward = Math.max(Math.abs(forward), 1e-6);
        double focalLength = centerY / Math.tan(Math.toRadians(verticalFovDegrees) / 2.0);
        double projectedX = centerX + horizontal * focalLength / safeForward;
        double projectedY = centerY - vertical * focalLength / safeForward;

        boolean onScreen = forward > 0
                && projectedX >= margin && projectedX <= width - margin
                && projectedY >= margin && projectedY <= height - margin;
        if (onScreen) {
            return new Indicator(projectedX, projectedY,
                    Math.atan2(projectedY - centerY, projectedX - centerX) + Math.PI / 2, true);
        }

        double directionX = projectedX - centerX;
        double directionY = projectedY - centerY;
        if (Math.abs(directionX) < 1e-6 && Math.abs(directionY) < 1e-6) {
            directionY = -1;
        }
        double scaleX = directionX == 0 ? Double.POSITIVE_INFINITY
                : (centerX - margin) / Math.abs(directionX);
        double scaleY = directionY == 0 ? Double.POSITIVE_INFINITY
                : (centerY - margin) / Math.abs(directionY);
        double scale = Math.min(scaleX, scaleY);
        double x = centerX + directionX * scale;
        double y = centerY + directionY * scale;
        double angle = Math.atan2(directionY, directionX) + Math.PI / 2;
        return new Indicator(x, y, angle, false);
    }

    record Indicator(double x, double y, double angle, boolean onScreen) {
    }
}
