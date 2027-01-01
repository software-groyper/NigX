package app.crimera.patches.newx.timeline.postfilter

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.models.fieldForOutlinedToStringLabel
import app.crimera.patches.newx.models.replaceBridge
import app.crimera.patches.newx.models.requirePublicFields
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.timeline.newXTimelineFilterPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.input
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val FILTER = "$EXTENSION_PACKAGE/timeline/AccountLocationFilter;"
private const val PICKER_FRAGMENT = "$EXTENSION_PACKAGE/timeline/AccountLocationPickerFragment;"
private const val STATS_FRAGMENT = "$EXTENSION_PACKAGE/timeline/HiddenStatsFragment;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val CONTINUATION = "Lkotlin/coroutines/jvm/internal/ContinuationImpl;"
private const val RECORD = "$FILTER->recordLocation($STRING$STRING)V"
private const val OBSERVE = "$FILTER->observeProfile($OBJECT$STRING)V"

@Suppress("unused")
val newXAccountLocationPatch =
    patch(
        name = "NewX: Filter by account location",
        description = "Hides posts by the country or region X reports in About This Account.",
        default = true,
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXTimelineFilterPatch, newXTimelineTextModelAdapterPatch)

        newXSettings {
            category(Categories.CONTENT) {
                input(
                    id = "newx.content.blocked_account_locations",
                    strings = settingStrings("piko_newx_account_location_title", summary = "piko_newx_account_location_summary"),
                    order = 401,
                    defaultValue = "[\"India\", \"Bangladesh\", \"Pakistan\", \"Nepal\", \"Sri Lanka\", \"Bhutan\", \"Afghanistan\", \"South Asia\", \"Indonesia\", \"Philippines\", \"Vietnam\", \"Cambodia\", \"Myanmar\", \"Laos\", \"Timor-Leste\", \"Southeast Asia\", \"Mongolia\", \"North Korea\", \"Uzbekistan\", \"Tajikistan\", \"Kyrgyzstan\", \"Turkmenistan\", \"Central Asia\", \"Iran\", \"Iraq\", \"Syria\", \"Yemen\", \"Jordan\", \"Lebanon\", \"Palestine\", \"Israel\", \"Western Asia\", \"Egypt\", \"Morocco\", \"Algeria\", \"Tunisia\", \"Libya\", \"Sudan\", \"North Africa\", \"Nigeria\", \"Ethiopia\", \"Kenya\", \"Ghana\", \"Tanzania\", \"Uganda\", \"Democratic Republic of the Congo\", \"South Africa\", \"Angola\", \"Mozambique\", \"Zambia\", \"Zimbabwe\", \"Cameroon\", \"Ivory Coast\", \"Senegal\", \"Mali\", \"Burkina Faso\", \"Niger\", \"Chad\", \"Somalia\", \"Rwanda\", \"Malawi\", \"Madagascar\", \"Benin\", \"Guinea\", \"Burundi\", \"South Sudan\", \"Sierra Leone\", \"Togo\", \"Liberia\", \"Central African Republic\", \"Eritrea\", \"Gambia\", \"Guinea-Bissau\", \"Lesotho\", \"Namibia\", \"Botswana\", \"Gabon\", \"Mauritania\", \"Congo\", \"Eswatini\", \"Djibouti\", \"Comoros\", \"Sao Tome and Principe\", \"Cabo Verde\", \"Equatorial Guinea\", \"Sub-Saharan Africa\", \"Brazil\", \"Mexico\", \"Argentina\", \"Colombia\", \"Peru\", \"Venezuela\", \"Ecuador\", \"Chile\", \"Bolivia\", \"Paraguay\", \"Uruguay\", \"Latin America\", \"Guatemala\", \"Honduras\", \"Nicaragua\", \"El Salvador\", \"Costa Rica\", \"Panama\", \"Belize\", \"Central America\", \"Haiti\", \"Dominican Republic\", \"Cuba\", \"Jamaica\", \"Caribbean\", \"Papua New Guinea\", \"Fiji\", \"Solomon Islands\", \"Vanuatu\", \"Samoa\", \"Kiribati\"]",
                    validatorClassDescriptor = FILTER,
                    visible = false,
                )
                customScreen(
                    id = "newx.content.blocked_account_locations.manage",
                    strings = settingStrings("piko_newx_account_location_title", summary = "piko_newx_account_location_summary"),
                    order = 401,
                    fragmentClassDescriptor = PICKER_FRAGMENT,
                )
                customScreen(
                    id = "newx.content.hidden_stats",
                    strings = settingStrings("piko_newx_hidden_stats_title", summary = "piko_newx_hidden_stats_summary"),
                    order = 402,
                    fragmentClassDescriptor = STATS_FRAGMENT,
                )
            }
        }

        execute {
            val classes = buildList { classDefForEach { add(it) } }
            val query = classes.withModelLabel("Lcom/x/android/main/", "AboutProfileQuery(rest_id=")
            val about = classes.withModelLabel("Lcom/x/android/main/fragment/", "AboutProfile(account_based_in=")
            val wrapper = classes.withModelLabel("Lcom/x/android/main/fragment/", "About_profile(aboutProfile=")
            val repositories = classes.filter { it.type.startsWith("Lcom/x/repositories/profile/") }
            val lookup = requireExactlyOne("About Profile lookup by account ID", repositories.flatMap { it.methods }
                .filter { method ->
                    method.parameterTypes.size == 2 && method.parameterTypes[1].toString() == CONTINUATION &&
                        method.returnType == OBJECT &&
                        method.implementation?.instructions?.any {
                            it.opcode == Opcode.NEW_INSTANCE && it.getReference<TypeReference>()?.type == query.type
                        } == true
                })
            val repository = mutableClassDefBy(lookup.definingClass)
            val mapper = requireExactlyOne("About Profile response mapper", repository.methods.filter {
                it.parameterTypes.size == 2 && it.parameterTypes[1].toString() == STRING &&
                    it.parameterTypes[0].toString().startsWith("Lcom/x/android/main/fragment/") &&
                    it.returnType.startsWith("Lcom/x/repositories/profile/")
            })
            val response = mutableClassDefBy(mapper.parameterTypes[0].toString())
            val outer = requireExactlyOne("About Profile wrapper field", response.fields.filter { it.type == wrapper.type })
            val inner = requireExactlyOne("About Profile model field", wrapper.fields.filter { it.type == about.type })
            val model = requireExactlyOne("About Profile model toString", about.methods.filter { it.name == "toString" })
            val country = model.fieldForOutlinedToStringLabel("AboutProfile(account_based_in=")
            require(country.type == STRING)
            response.requirePublicFields(listOf(outer))
            mutableClassDefBy(wrapper.type).requirePublicFields(listOf(inner))
            mutableClassDefBy(about.type).requirePublicFields(listOf(country))

            val idType = lookup.parameterTypes[0].toString()
            val idConstructor = requireExactlyOne("Profile account ID constructor", mutableClassDefBy(idType).methods.filter {
                it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == listOf(STRING)
            })
            val repositoryConstructor = requireExactlyOne("About Profile repository constructor", repository.methods.filter {
                it.name == "<init>"
            })
            val extension = mutableClassDefBy(FILTER)

            extension.replaceBridge("lookupById", "$OBJECT$STRING$OBJECT", OBJECT, minLocals = 1) { bridge ->
                val source = bridge.p0Register
                val id = source + 1
                val callback = source + 2
                checkCast(source, repository.type)
                checkCast(callback, CONTINUATION)
                newInstance(0, idType)
                invokeDirect(idConstructor, 0, id)
                invokeVirtual(lookup, source, 0, callback)
                moveResult(0, OBJECT)
                returnObject(0)
            }

            extension.replaceBridge("observeProfile", "$OBJECT$STRING", "V") { bridge ->
                val payload = bridge.p0Register
                val id = payload + 1
                checkCast(payload, response.type)
                iget(payload, payload, outer)
                ifEqz(payload, Target.Local("missing"))
                iget(payload, payload, inner)
                ifEqz(payload, Target.Local("missing"))
                iget(payload, payload, country)
                invokeStatic(methodReference(RECORD), id, payload)
                returnVoid()
                label("missing")
                constInt(payload, 0)
                invokeStatic(methodReference(RECORD), id, payload)
                returnVoid()
            }

            mapper.insertHook(index = 0, relocateBranchTargets = false) {
                invokeStatic(methodReference(OBSERVE), mapper.p0Register, mapper.p0Register + 1)
            }
            val constructorEnd = requireExactlyOne("About Profile constructor return", repositoryConstructor.implementation!!
                .instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_VOID }).index
            repositoryConstructor.insertHook(index = constructorEnd, relocateBranchTargets = true) {
                invokeStatic(methodReference("$FILTER->rememberRepository($OBJECT)V"), repositoryConstructor.p0Register)
            }
        }
    }

private fun List<ClassDef>.withModelLabel(scope: String, label: String): ClassDef =
    requireExactlyOne(label, filter { cls ->
        cls.type.startsWith(scope) && cls.methods.any { method ->
            method.name == "toString" && method.implementation?.instructions?.any {
                (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
                    it.getReference<StringReference>()?.string == label
            } == true
        }
    })
