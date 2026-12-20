package org.sample;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.ValueLayout;

public final class NativeApplication {
    public static void main(String[] arguments) {
        Linker linker = Linker.nativeLinker();
        System.out.println(linker.downcallHandle(
            linker.defaultLookup().find("strlen").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS)));
        System.out.println("native-access-ready");
    }
}
