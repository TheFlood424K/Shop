package com.theflood424k.shoprevanced.testsupport;

import java.lang.reflect.Field;

import sun.misc.Unsafe;

/**
 * Test-only reflection utilities.
 * <p>
 * Prefer using this helper instead of spreading reflective hacks across tests.
 */
public final class TestReflection {

    private static final Unsafe UNSAFE = resolveUnsafe();

    private TestReflection() {}

    private static Unsafe resolveUnsafe() {
        try {
            Field theUnsafe = Unsafe.class.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            return (Unsafe) theUnsafe.get(null);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError("sun.misc.Unsafe is unavailable in this JDK: " + e);
        }
    }

    /**
     * Allocates a new instance of {@code type} without invoking any constructor.
     * <p>
     * Mockito 5.25+ and MockBukkit 4.131+ no longer ship Objenesis on the test
     * classpath, so this helper uses the JDK-provided {@code sun.misc.Unsafe}
     * directly (the same mechanism {@code ObjenesisStd} used internally).
     */
    @SuppressWarnings("unchecked")
    public static <T> T allocateInstance(Class<T> type) {
        try {
            return (T) UNSAFE.allocateInstance(type);
        } catch (Exception e) {
            throw new RuntimeException("Failed to allocate instance for " + type.getName(), e);
        }
    }

    public static void setField(Object target, String fieldName, Object value) {
        try {
            Field field = findField(target.getClass(), fieldName);
            field.setAccessible(true);
            field.set(target, value);
        } catch (Exception e) {
            throw new RuntimeException("Failed to set field '" + fieldName + "' on " + target.getClass().getName(), e);
        }
    }

    private static Field findField(Class<?> type, String fieldName) throws NoSuchFieldException {
        Class<?> cur = type;
        while (cur != null) {
            try {
                return cur.getDeclaredField(fieldName);
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + fieldName);
    }
}



