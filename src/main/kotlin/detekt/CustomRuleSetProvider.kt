package detekt

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class CustomRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("custom-rules")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::PlatformTypeUnhandled,
                ::PlatformTypeAudit,
            ),
        )
}
