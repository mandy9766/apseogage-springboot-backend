package com.ssafy.apseogage.financial.settlement.infrastructure;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.integration.domain.NormalizedPosDailySales;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.*;
import com.ssafy.apseogage.financial.integration.infrastructure.posfile.StandardPosFileParser.ParsedRow;
import com.ssafy.apseogage.financial.importfile.domain.ImportDigest;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Financial Batch용 POS 저장. 호출 서비스의 한 트랜잭션 안에서만 사용한다. */
@Repository
public class JdbcPosImportRepository {

	private final JdbcTemplate jdbc;

	public JdbcPosImportRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public record FileContext(long dataSourceId, String fileType, String sourceType, String status,
			String connectionStatus, String fileHash, String storageLocation) { }

	public FileContext lockFile(long businessId, long storeId, long importId) {
		// Shared with public Import intake/worker, before taking any source/file row lock.
		jdbc.queryForList("select pg_advisory_xact_lock(?)", businessId);
		return jdbc.query("""
			SELECT f.data_source_id, f.file_type, d.source_type, f.status, d.connection_status, f.file_hash, f.storage_location
			FROM financial.import_file f JOIN financial.data_source d ON d.data_source_id=f.data_source_id
			WHERE f.import_file_id=? AND f.business_id=? AND f.store_id=? AND d.business_id=? AND d.store_id=?
			FOR UPDATE OF d, f
			""", (rs, n) -> new FileContext(rs.getLong("data_source_id"), rs.getString("file_type"),
				rs.getString("source_type"), rs.getString("status"), rs.getString("connection_status"),
				rs.getString("file_hash"), rs.getString("storage_location")),
			importId, businessId, storeId, businessId, storeId).stream().findFirst().orElseThrow(BusinessException::notFound);
	}

	public boolean insertIfNew(FileContext file, long businessId, long storeId, long importId,
			NormalizedPosDailySales row, String fingerprint, String payloadHash, OffsetDateTime now) {
		var existing = jdbc.query("""
			SELECT business_id, gross_sales_amount, cancel_amount, refund_amount, net_sales_amount, order_count,
			is_business_day, source_record_id FROM financial.pos_daily_sales
			WHERE business_id=? AND store_id=? AND sales_date=? AND payment_method=?
			FOR UPDATE
			""", (rs, n) -> rs.getLong("business_id") == businessId && rs.getLong("gross_sales_amount") == row.grossSalesAmount()
				&& rs.getLong("cancel_amount") == row.cancelAmount() && rs.getLong("refund_amount") == row.refundAmount()
				&& rs.getLong("net_sales_amount") == row.netSalesAmount() && rs.getInt("order_count") == row.orderCount()
				&& rs.getBoolean("is_business_day") == row.businessDay(),
			businessId, storeId, row.salesDate(), row.paymentMethod().name());
		if (!existing.isEmpty()) {
			if (existing.stream().anyMatch(equal -> !equal)) throw conflict();
			return false;
		}

		var sourceIds = jdbc.query("""
			INSERT INTO financial.source_record
			(data_source_id,business_id,store_id,import_file_id,source_fingerprint,record_type,received_at,
			payload_location,payload_hash,record_status,created_at,updated_at)
			VALUES (?,?,?,?,?,'POS_SALE',?,?,?,'NORMALIZED',?,?)
			ON CONFLICT DO NOTHING RETURNING source_record_id
			""", (rs, n) -> rs.getLong(1), file.dataSourceId(), businessId, storeId, importId, fingerprint,
			now, file.storageLocation(), payloadHash, now, now);
		if (sourceIds.isEmpty()) throw conflict();

		int inserted = jdbc.update("""
			INSERT INTO financial.pos_daily_sales
			(sales_date,day_of_week,is_business_day,payment_method,gross_sales_amount,cancel_amount,refund_amount,
			net_sales_amount,order_count,created_at,updated_at,business_id,data_source_id,source_record_id,store_id)
			VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
			ON CONFLICT (data_source_id,store_id,sales_date,payment_method) DO NOTHING
			""", row.salesDate(), row.salesDate().getDayOfWeek().name(), row.businessDay(), row.paymentMethod().name(),
			row.grossSalesAmount(), row.cancelAmount(), row.refundAmount(), row.netSalesAmount(), row.orderCount(),
			now, now, businessId, file.dataSourceId(), sourceIds.getFirst(), storeId);
		if (inserted != 1) throw conflict();
		return true;
	}

	public record DailyKey(LocalDate date, String method) {}
    /** A cross-file duplicate must retain its original lineage, particularly synthetic observations. */
    public void requireCompatibleOrigins(long business,long store,List<ParsedRow> rows,
            com.ssafy.apseogage.financial.importfile.domain.ImportProvenance incoming) {
        var keys=rows.stream().map(r->key(r.value())).distinct().toList();
        for(int start=0;start<keys.size();start+=250) {
            var batch=keys.subList(start,Math.min(start+250,keys.size()));
            var args=new ArrayList<Object>();args.add(business);args.add(store);
            for(var key:batch){args.add(key.date());args.add(key.method());}
            String tuples=String.join(",",Collections.nCopies(batch.size(),"(?,?)"));
            var origins=jdbc.query("""
                SELECT COALESCE(f.provenance_kind,'UNKNOWN'),f.dataset_version,f.manifest_hash
                FROM financial.pos_daily_sales p LEFT JOIN financial.source_record s ON s.source_record_id=p.source_record_id
                LEFT JOIN financial.import_file f ON f.import_file_id=s.import_file_id AND f.business_id=p.business_id AND f.store_id=p.store_id
                WHERE p.business_id=? AND p.store_id=? AND (p.sales_date,p.payment_method) IN (
                """+tuples+")",(rs,n)->new com.ssafy.apseogage.financial.importfile.domain.ImportProvenance(rs.getString(1),rs.getString(2),rs.getString(3)),args.toArray());
            if(origins.stream().anyMatch(origin->!origin.canShareObservation(incoming)))throw conflict();
        }
    }
	public record Values(long gross, long cancel, long refund, long net, int orders, boolean businessDay) {}
	public static DailyKey key(NormalizedPosDailySales row) { return new DailyKey(row.salesDate(),row.paymentMethod().name()); }
	public static Values values(NormalizedPosDailySales row) { return new Values(row.grossSalesAmount(),row.cancelAmount(),row.refundAmount(),row.netSalesAmount(),row.orderCount(),row.businessDay()); }

	/** Read only requested keys in bounded batches, including files with widely separated dates. */
	public Map<DailyKey, Set<Values>> existing(long businessId, long storeId, List<ParsedRow> rows) {
		Map<DailyKey, Set<Values>> result=new HashMap<>();
		List<DailyKey> keys=rows.stream().map(r -> key(r.value())).distinct().toList();
		for(int start=0;start<keys.size();start+=250) {
			var batch=keys.subList(start,Math.min(start+250,keys.size()));
			List<Object> parameters=new ArrayList<>(); parameters.add(businessId); parameters.add(storeId);
			for(var key:batch) { parameters.add(key.date()); parameters.add(key.method()); }
			String placeholders=String.join(",",Collections.nCopies(batch.size(),"(?,?)"));
			jdbc.query("select sales_date,payment_method,gross_sales_amount,cancel_amount,refund_amount,net_sales_amount,order_count,is_business_day from financial.pos_daily_sales where business_id=? and store_id=? and (sales_date,payment_method) in ("+placeholders+")",
				(org.springframework.jdbc.core.RowCallbackHandler) rs -> result.computeIfAbsent(new DailyKey(rs.getObject("sales_date",LocalDate.class),rs.getString("payment_method")),k -> new HashSet<>())
					.add(new Values(rs.getLong("gross_sales_amount"),rs.getLong("cancel_amount"),rs.getLong("refund_amount"),rs.getLong("net_sales_amount"),rs.getInt("order_count"),rs.getBoolean("is_business_day"))),parameters.toArray());
		}
		return result;
	}

	/** Reconciled new rows only. Both bounded batches participate in the caller's atomic Import transaction. */
	public void insertRows(FileContext file,long businessId,long storeId,long importId,List<ParsedRow> rows,OffsetDateTime now) {
		if(rows.isEmpty()) return;
		List<Object[]> sources=new ArrayList<>();
		List<String> fingerprints=new ArrayList<>();
		for(var source:rows) {
			var row=source.value();
			String canonical=String.join("|","POS_SALE",Long.toString(file.dataSourceId()),Long.toString(storeId),row.salesDate().toString(),row.paymentMethod().name(),Long.toString(row.grossSalesAmount()),Long.toString(row.cancelAmount()),Long.toString(row.refundAmount()),Long.toString(row.netSalesAmount()),Integer.toString(row.orderCount()),Boolean.toString(row.businessDay()));
			String fingerprint=ImportDigest.bytes(canonical.getBytes(StandardCharsets.UTF_8)); fingerprints.add(fingerprint);
			sources.add(new Object[]{file.dataSourceId(),businessId,storeId,importId,fingerprint,now,file.storageLocation(),ImportDigest.bytes(source.rawLine().getBytes(StandardCharsets.UTF_8)),now,now});
		}
		batch("insert into financial.source_record(data_source_id,business_id,store_id,import_file_id,source_fingerprint,record_type,received_at,payload_location,payload_hash,record_status,created_at,updated_at) values (?,?,?,?,?,'POS_SALE',?,?,?,'NORMALIZED',?,?)",sources);
		Map<String,Long> ids=new HashMap<>();
		jdbc.query("select source_fingerprint,source_record_id from financial.source_record where import_file_id=? and business_id=? and store_id=?",(org.springframework.jdbc.core.RowCallbackHandler)rs -> ids.put(rs.getString(1),rs.getLong(2)),importId,businessId,storeId);
		List<Object[]> sales=new ArrayList<>();
		for(int i=0;i<rows.size();i++) {
			var row=rows.get(i).value();
			sales.add(new Object[]{row.salesDate(),row.salesDate().getDayOfWeek().name(),row.businessDay(),row.paymentMethod().name(),row.grossSalesAmount(),row.cancelAmount(),row.refundAmount(),row.netSalesAmount(),row.orderCount(),now,now,businessId,file.dataSourceId(),ids.get(fingerprints.get(i)),storeId});
		}
		batch("insert into financial.pos_daily_sales(sales_date,day_of_week,is_business_day,payment_method,gross_sales_amount,cancel_amount,refund_amount,net_sales_amount,order_count,created_at,updated_at,business_id,data_source_id,source_record_id,store_id) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",sales);
	}
	private void batch(String sql,List<Object[]> rows) {
		for(int i=0;i<rows.size();i+=250) jdbc.batchUpdate(sql,rows.subList(i,Math.min(i+250,rows.size())));
	}

	private static BusinessException conflict() {
		return new BusinessException(ErrorCode.DUPLICATE_IMPORT, "같은 매장·일자·결제수단의 기존 매출과 충돌합니다. 원본을 확인해 주세요.");
	}
}
