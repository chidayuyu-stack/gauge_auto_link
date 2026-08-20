package com.caca.gauge_auto_link;

public final class DirectionIndicatorGeometryRegressionTest {
    private static final double EPSILON = 1e-6;

    public static void main(String[] args) {
        frontTargetStaysCentered();
        offscreenTargetIsClampedToEdge();
        targetBehindPointsTowardScreenEdge();
    }

    private static void frontTargetStaysCentered() {
        DirectionIndicatorGeometry.Indicator indicator =
                DirectionIndicatorGeometry.project(0, 0, 10, 320, 180, 70, 16);

        requireClose(indicator.x(), 160);
        requireClose(indicator.y(), 90);
        require(indicator.onScreen(), "Front target should be on screen");
    }

    private static void offscreenTargetIsClampedToEdge() {
        DirectionIndicatorGeometry.Indicator indicator =
                DirectionIndicatorGeometry.project(20, 0, 5, 320, 180, 70, 16);

        requireClose(indicator.x(), 304);
        require(indicator.y() >= 16 && indicator.y() <= 164, "Y should stay inside margin");
        require(!indicator.onScreen(), "Offscreen target should be marked off screen");
    }

    private static void targetBehindPointsTowardScreenEdge() {
        DirectionIndicatorGeometry.Indicator indicator =
                DirectionIndicatorGeometry.project(-4, 0, -5, 320, 180, 70, 16);

        requireClose(indicator.x(), 16);
        require(indicator.y() >= 16 && indicator.y() <= 164, "Y should stay inside margin");
        require(!indicator.onScreen(), "Behind target should be marked off screen");
    }

    private static void requireClose(double actual, double expected) {
        if (Math.abs(actual - expected) > EPSILON) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
