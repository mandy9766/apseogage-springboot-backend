package com.ssafy.apseogage.financial.pattern.application;

import com.ssafy.apseogage.financial.pattern.domain.Direction;
import com.ssafy.apseogage.financial.pattern.domain.Frequency;
import com.ssafy.apseogage.financial.pattern.domain.RecurringCategory;
import java.util.List;

/** AI-I06 포트. Financial은 Safe Context만 넘기고 모델 구현을 알지 않는다. */
public interface TransactionClassificationGateway {

	Suggestion suggest(Context context);

	record Context(Direction direction, Frequency frequency, String occurrenceCountBand,
			String amountPattern, List<RecurringCategory> alternatives, List<String> memoKeywords, String merchantDescriptor) {
		public Context(Direction direction, Frequency frequency, String count, String amount,
                List<RecurringCategory> alternatives, List<String> memoKeywords) {
            this(direction, frequency, count, amount, alternatives, memoKeywords, "");
        }
        public Context {
			alternatives = List.copyOf(alternatives);
			memoKeywords = List.copyOf(memoKeywords);
		}
		public Context(Direction direction, Frequency frequency, String count, String amount,
				List<RecurringCategory> alternatives) {
			this(direction, frequency, count, amount, alternatives, List.of());
		}
		public boolean hasSemanticEvidence() { return !alternatives.isEmpty() || !memoKeywords.isEmpty() || (merchantDescriptor != null && !merchantDescriptor.isBlank()); }
	}

	record Suggestion(RecurringCategory category, int confidenceBasisPoints, String reason) {}
}
