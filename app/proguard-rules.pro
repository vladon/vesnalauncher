# R8 9.5.29 produces nondeterministic parameter types when optimizing this coroutine
# flow method and its synthetic accessor. Revisit both rules when upgrading R8 or
# coroutines.
-keep,allowobfuscation class kotlinx.coroutines.flow.FlowKt__LimitKt {
    private static java.lang.Object emitAbort$FlowKt__LimitKt(kotlinx.coroutines.flow.FlowCollector, java.lang.Object, java.lang.Object, kotlin.coroutines.Continuation);
}
-keepclassmembers,allowobfuscation class kotlinx.coroutines.flow.FlowKt__LimitKt {
    public static java.lang.Object access$emitAbort$FlowKt__LimitKt(kotlinx.coroutines.flow.FlowCollector, java.lang.Object, java.lang.Object, kotlin.coroutines.Continuation);
}
