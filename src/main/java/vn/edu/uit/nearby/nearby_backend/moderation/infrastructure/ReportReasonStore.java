package vn.edu.uit.nearby.nearby_backend.moderation.infrastructure;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;

/**
 * {@code report_reasons}: the reason catalogue of A34 (FR-MD-01; editing is FR-MD-10,
 * R2).
 */
@Repository
public class ReportReasonStore {

	private static final String COLUMNS = "id, code, label, target_types, sort_order, active";

	private final JdbcClient jdbc;

	public ReportReasonStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public record ReportReason(short id, String code, String label, Set<ReportTargetType> targetTypes, int sortOrder,
			boolean active) {

		public boolean fits(ReportTargetType targetType) {
			return active && targetTypes.contains(targetType);
		}

	}

	public Optional<ReportReason> findById(short id) {
		return jdbc.sql("SELECT " + COLUMNS + " FROM report_reasons WHERE id = :id")
			.param("id", id)
			.query(ReportReasonStore::rowOf)
			.optional();
	}

	/**
	 * The active reasons of a target type, in catalogue order (A34).
	 */
	public List<ReportReason> activeFor(ReportTargetType targetType) {
		return jdbc
			.sql("SELECT " + COLUMNS + " FROM report_reasons WHERE active AND :type = ANY (target_types)"
					+ " ORDER BY sort_order, id")
			.param("type", targetType.name())
			.query(ReportReasonStore::rowOf)
			.list();
	}

	public List<ReportReason> all() {
		return jdbc.sql("SELECT " + COLUMNS + " FROM report_reasons ORDER BY sort_order, id")
			.query(ReportReasonStore::rowOf)
			.list();
	}

	private static ReportReason rowOf(ResultSet rs, int row) throws SQLException {
		Array types = rs.getArray("target_types");
		Set<ReportTargetType> targetTypes = Arrays.stream((String[]) types.getArray())
			.map(ReportTargetType::valueOf)
			.collect(Collectors.toUnmodifiableSet());
		return new ReportReason(rs.getShort("id"), rs.getString("code"), rs.getString("label"), targetTypes,
				rs.getInt("sort_order"), rs.getBoolean("active"));
	}

}
