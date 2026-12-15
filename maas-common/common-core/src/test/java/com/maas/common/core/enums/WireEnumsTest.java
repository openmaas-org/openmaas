package com.maas.common.core.enums;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** {@link WireEnums} 容错解析单测（读路径脏数据不抛异常）。 */
class WireEnumsTest {

    /** 测试用枚举。 */
    private enum Kind {
        A("a");

        private final String wire;

        Kind(String wire) {
            this.wire = wire;
        }

        String wire() {
            return wire;
        }

        static Kind fromWire(String value) {
            for (Kind k : values()) {
                if (k.wire.equalsIgnoreCase(value)) {
                    return k;
                }
            }
            throw new IllegalArgumentException("unknown Kind: " + value);
        }
    }

    @Test
    void resolvesKnownValue() {
        assertEquals(Kind.A, WireEnums.safe(() -> Kind.fromWire("a")));
    }

    @Test
    void unknownValueDegradesToNull() {
        assertNull(WireEnums.safe(() -> Kind.fromWire("nope")));
    }

    @Test
    void nullSupplierReturnsNull() {
        assertNull(WireEnums.safe(null));
    }

    @Test
    void nullValueDegradesToNull() {
        assertNull(WireEnums.safe(() -> Kind.fromWire(null)));
    }
}
