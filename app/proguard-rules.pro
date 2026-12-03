# R8 9.5.29 produces nondeterministic parameter types when optimizing this coroutine
# flow method. Preserve only this method for reproducible signed releases; remove
# this rule after verifying the issue is fixed in the shipped R8/coroutines versions.
-keep,allowobfuscation class kotlinx.coroutines.flow.FlowKt__LimitKt {
    private static java.lang.Object emitAbort$FlowKt__LimitKt(kotlinx.coroutines.flow.FlowCollector, java.lang.Object, java.lang.Object, kotlin.coroutines.Continuation);
}
