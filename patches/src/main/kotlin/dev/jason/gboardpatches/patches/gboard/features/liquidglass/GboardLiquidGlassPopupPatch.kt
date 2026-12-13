package dev.jason.gboardpatches.patches.gboard.features.liquidglass

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import dev.jason.gboardpatches.patches.gboard.shared.addHelperMethodIfMissing
import dev.jason.gboardpatches.patches.gboard.shared.applyVoidExitLifecycleDelegate
import dev.jason.gboardpatches.patches.gboard.shared.gboardPatchesExtensionCarrierPatch
import dev.jason.gboardpatches.patches.gboard.shared.mutableClass
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallEmitter
import dev.jason.gboardpatches.patches.gboard.shared.runtimeabi.RuntimeCallId
import dev.jason.gboardpatches.patches.shared.Constants.COMPATIBILITY_GBOARD

private val EXPLICIT_POPUP_CLASSES = setOf(
    "Lcom/google/android/libraries/inputmethod/popup/MaterialRectangularPopupView;",
    "Lcom/google/android/libraries/inputmethod/popup/SilkRectangularPopupView;",
    "Lcom/google/android/libraries/inputmethod/accesspoint/impl/AccessPointDragPopupView;",
)

private val VIEW_ROOT_TYPES = setOf(
    "Landroid/view/View;",
    "Landroid/view/ViewGroup;",
    "Landroid/widget/FrameLayout;",
    "Landroid/widget/LinearLayout;",
    "Landroid/widget/RelativeLayout;",
)

internal val gboardLiquidGlassPopupPatch = bytecodePatch(
    description = "Hooks Gboard key preview, long-press popup views, and WindowManager/PopupWindow popup hosts for Liquid Glass styling.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)
    dependsOn(gboardPatchesExtensionCarrierPatch)

    execute {
        val allClasses = mutableListOf<ClassDef>()
        classDefForEach { allClasses.add(it) }
        val classByType = HashMap<String, ClassDef>(allClasses.size)
        allClasses.forEach { classByType[it.type] = it }

        fun isViewHierarchy(startType: String?): Boolean {
            var cur = startType
            var depth = 0
            while (cur != null && depth < 14) {
                if (cur in VIEW_ROOT_TYPES) return true
                cur = classByType[cur]?.superclass
                depth++
            }
            return false
        }

        fun allInterfaces(startType: String): Set<String> {
            val out = LinkedHashSet<String>()
            var cur: String? = startType
            var depth = 0
            while (cur != null && depth < 14) {
                val cls = classByType[cur] ?: break
                cls.interfaces.forEach { iface ->
                    if (!iface.startsWith("Landroid/") &&
                        !iface.startsWith("Ljava/") &&
                        !iface.startsWith("Landroidx/") &&
                        !iface.startsWith("Lj$/")
                    ) {
                        out.add(iface)
                    }
                }
                cur = cls.superclass
                depth++
            }
            return out
        }

        val popupPackageViewClasses = allClasses.filter { classDef ->
            val flags = classDef.accessFlags
            (flags and (AccessFlags.ABSTRACT.value or AccessFlags.INTERFACE.value)) == 0 &&
                (classDef.type in EXPLICIT_POPUP_CLASSES ||
                    (classDef.type.startsWith("Lcom/google/android/libraries/inputmethod/popup/") &&
                        isViewHierarchy(classDef.superclass)))
        }

        val candidateInterfaces = LinkedHashSet<String>()
        popupPackageViewClasses.forEach { cls ->
            candidateInterfaces.addAll(allInterfaces(cls.type))
        }

        val interfaceImplCounts = HashMap<String, Int>()
        if (candidateInterfaces.isNotEmpty()) {
            allClasses.forEach { cls ->
                if ((cls.accessFlags and AccessFlags.INTERFACE.value) == 0) {
                    cls.interfaces.forEach { iface ->
                        if (iface in candidateInterfaces) {
                            interfaceImplCounts[iface] = (interfaceImplCounts[iface] ?: 0) + 1
                        }
                    }
                }
            }
        }
        val popupInterfaces = candidateInterfaces.filter { iface ->
            val count = interfaceImplCounts[iface] ?: 0
            count in 1..40
        }.toSet()

        val targetTypes = LinkedHashSet<String>()
        popupPackageViewClasses.forEach { targetTypes.add(it.type) }

        // LiquidGboard exact popup fingerprint: LinearLayout/FrameLayout subclass with a method
        // taking >= 5 params where param[0] is SoftKeyboardView and param[4] is ActionDef.
        allClasses.forEach { classDef ->
            val flags = classDef.accessFlags
            if ((flags and (AccessFlags.ABSTRACT.value or AccessFlags.INTERFACE.value)) != 0) {
                return@forEach
            }
            if (classDef.superclass != "Landroid/widget/LinearLayout;" &&
                classDef.superclass != "Landroid/widget/FrameLayout;"
            ) {
                return@forEach
            }
            val matchesPopupBind = classDef.methods.any { method ->
                val params = method.parameterTypes
                params.size >= 5 &&
                    params[0] == "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyboardView;" &&
                    params[4] == "Lcom/google/android/libraries/inputmethod/metadata/ActionDef;"
            }
            if (matchesPopupBind) {
                targetTypes.add(classDef.type)
            }
        }

        if (popupInterfaces.isNotEmpty()) {
            allClasses.forEach { classDef ->
                val flags = classDef.accessFlags
                if ((flags and (AccessFlags.ABSTRACT.value or AccessFlags.INTERFACE.value)) != 0) {
                    return@forEach
                }
                val simple = classDef.type
                if (simple.contains("SoftKeyView") || simple.contains("InputView")) return@forEach
                if (isViewHierarchy(classDef.superclass) &&
                    allInterfaces(classDef.type).any { it in popupInterfaces }
                ) {
                    targetTypes.add(classDef.type)
                }
            }
        }

        targetTypes.forEach { targetType ->
            val mutable = mutableClass(targetType)
            val existing = mutable.methods.firstOrNull {
                it.name == "onAttachedToWindow" &&
                    it.returnType == "V" &&
                    it.parameterTypes.isEmpty()
            }
            if (existing != null) {
                existing.applyVoidExitLifecycleDelegate(
                    RuntimeCallId.LIQUID_GLASS_RUNTIME_ON_POPUP_ATTACHED,
                    "p0",
                )
            } else {
                val superType = mutable.superclass ?: "Landroid/widget/FrameLayout;"
                mutable.addHelperMethodIfMissing(
                    name = "onAttachedToWindow",
                    parameterTypes = emptyList(),
                    returnType = "V",
                    accessFlags = AccessFlags.PROTECTED.value,
                    registerCount = 1,
                    body = """
                        invoke-super {p0}, $superType->onAttachedToWindow()V
                        ${RuntimeCallEmitter.invoke(RuntimeCallId.LIQUID_GLASS_RUNTIME_ON_POPUP_ATTACHED, "p0")}
                        return-void
                    """,
                )
            }
        }

        // Also intercept WindowManager.addView(View, LayoutParams) and PopupWindow.setContentView(View)
        // in Gboard classes so obfuscated or XML-inflated popup views are always captured.
        var windowHooks = 0
        allClasses.forEach { classDef ->
            val type = classDef.type
            if (type.startsWith("Landroid/") ||
                type.startsWith("Landroidx/") ||
                type.startsWith("Ljava/") ||
                type.startsWith("Lkotlin/") ||
                type.startsWith("Lj$/") ||
                type.startsWith("Ldev/jason/gboardpatches/")
            ) {
                return@forEach
            }
            val candidateMethods = classDef.methods.filter { method ->
                val insns = method.implementation?.instructions ?: return@filter false
                insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@any false
                    isPopupHostCall(ref)
                }
            }
            if (candidateMethods.isEmpty()) return@forEach

            val mutableCls = mutableClass(type)
            candidateMethods.forEach { origMethod ->
                val mutableMethod = mutableCls.methods.firstOrNull {
                    it.name == origMethod.name &&
                        it.returnType == origMethod.returnType &&
                        it.parameterTypes == origMethod.parameterTypes
                } ?: return@forEach
                val insns = mutableMethod.implementation?.instructions?.toList() ?: return@forEach
                val callIndices = insns.indices.filter { idx ->
                    val ref = (insns[idx] as? ReferenceInstruction)?.reference as? MethodReference
                    ref != null && isPopupHostCall(ref)
                }
                callIndices.asReversed().forEach { idx ->
                    val insn = insns[idx]
                    val viewReg = when (insn) {
                        is FiveRegisterInstruction -> insn.registerD
                        is RegisterRangeInstruction -> insn.startRegister + 1
                        else -> -1
                    }
                    if (viewReg in 0..15) {
                        mutableMethod.addInstructions(
                            idx,
                            RuntimeCallEmitter.invoke(
                                RuntimeCallId.LIQUID_GLASS_RUNTIME_ON_POPUP_ATTACHED,
                                "v$viewReg",
                            ),
                        )
                        windowHooks++
                    }
                }
            }
        }

        check(targetTypes.isNotEmpty() || windowHooks > 0) {
            "No Gboard popup view classes or popup host calls found for Liquid Glass popup hook"
        }
    }
}

private fun isPopupHostCall(ref: MethodReference): Boolean {
    if (ref.definingClass == "Landroid/view/WindowManager;" &&
        ref.name == "addView" &&
        ref.parameterTypes.firstOrNull() == "Landroid/view/View;"
    ) {
        return true
    }
    if (ref.definingClass == "Landroid/widget/PopupWindow;" &&
        ((ref.name == "setContentView" && ref.parameterTypes == listOf("Landroid/view/View;")) ||
            (ref.name == "<init>" && ref.parameterTypes.firstOrNull() == "Landroid/view/View;"))
    ) {
        return true
    }
    return false
}
