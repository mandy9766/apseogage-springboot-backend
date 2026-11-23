package com.ssafy.apseogage.financial.transaction.application;

import com.ssafy.apseogage.financial.transaction.infrastructure.TransactionListReader;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionListService {

	public record Result(List<TransactionListReader.Row> content, TransactionListReader.Summary summary) { }
	private final TransactionListReader reader;
	public TransactionListService(TransactionListReader reader) { this.reader = reader; }

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Result list(TransactionListReader.Filter filter, int page, int size) {
		return new Result(reader.list(filter, Math.multiplyExact((long) page, size), size), reader.summary(filter));
	}
}
