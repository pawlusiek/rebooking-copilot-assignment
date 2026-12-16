package com.rebooking.adapter.json;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rebooking.domain.model.Money;
import com.rebooking.domain.model.Recommendation;
import com.rebooking.domain.model.Recommendation.FeeUsed;
import com.rebooking.domain.model.Recommendation.FxUsed;
import com.rebooking.domain.model.Recommendation.InconvenienceItem;
import com.rebooking.domain.model.Recommendation.RejectedOffer;
import com.rebooking.domain.model.Recommendation.SavingsBreakdown;
import com.rebooking.domain.model.RiskFlag;

import java.util.List;

/**
 * The JSON shape of a recommendation, shared by every adapter that returns one. Money is written
 * as an exact decimal string so no precision is lost on the way out.
 */
public final class RecommendationJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private RecommendationJson() {
    }

    public static ArrayNode toJson(List<Recommendation> recommendations) {
        ArrayNode array = MAPPER.createArrayNode();
        recommendations.forEach(r -> array.add(toJson(r)));
        return array;
    }

    public static ObjectNode toJson(Recommendation r) {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("pnr", r.pnr());
        n.put("decision", r.decision().name());
        n.put("chosenOfferId", r.chosenOfferId());
        n.put("confidence", r.confidence().name());
        n.put("autoEligible", r.autoEligible());
        strings(n.putArray("autoIneligibleReasons"), r.autoIneligibleReasons());
        n.set("savings", r.savings() == null ? null : savings(r.savings()));
        ArrayNode flags = n.putArray("riskFlags");
        r.riskFlags().stream().map(RiskFlag::name).forEach(flags::add);
        strings(n.putArray("reasons"), r.reasons());
        ArrayNode rejected = n.putArray("rejectedOffers");
        for (RejectedOffer o : r.rejectedOffers()) {
            rejected.addObject().put("offerId", o.offerId()).put("reason", o.reason());
        }
        n.set("fxUsed", r.fxUsed() == null ? null : fx(r.fxUsed()));
        n.set("feeUsed", r.feeUsed() == null ? null : fee(r.feeUsed()));
        n.put("fareFeedCapturedAt", r.fareFeedCapturedAt().toString());
        return n;
    }

    private static ObjectNode savings(SavingsBreakdown s) {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("currency", s.netSaving().currency().getCurrencyCode());
        n.put("grossSaving", amount(s.grossSaving()));
        n.put("changeFeeTotal", amount(s.changeFeeTotal()));
        n.put("netSaving", amount(s.netSaving()));
        n.put("baseThreshold", amount(s.baseThreshold()));
        ArrayNode items = n.putArray("inconveniences");
        for (InconvenienceItem i : s.inconveniences()) {
            items.addObject().put("type", i.type()).put("description", i.description())
                    .put("percentOfFare", i.percentOfFare().toPlainString()).put("amount", amount(i.amount()));
        }
        n.put("requiredSaving", amount(s.requiredSaving()));
        n.put("margin", amount(s.margin()));
        return n;
    }

    private static ObjectNode fx(FxUsed f) {
        return MAPPER.createObjectNode().put("from", f.from().getCurrencyCode()).put("to", f.to().getCurrencyCode())
                .put("rate", f.rate().toPlainString()).put("source", f.source());
    }

    private static ObjectNode fee(FeeUsed f) {
        return MAPPER.createObjectNode().put("source", f.source()).put("currency", f.total().currency().getCurrencyCode())
                .put("perPassenger", amount(f.perPassenger())).put("total", amount(f.total()));
    }

    private static String amount(Money m) {
        return m.amount().toPlainString();
    }

    private static void strings(ArrayNode array, List<String> values) {
        values.forEach(array::add);
    }
}
