package db.migration;

import com.uitmerch.backend.common.util.NameNormalizer;
import com.uitmerch.backend.common.util.SlugGenerator;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * P2 PR C, step 2 of 3: fills {@code organizations.slug} and {@code name_normalized} with the application's own
 * {@link NameNormalizer} and {@link SlugGenerator}, so SQL and Java can never disagree about what "the same name" is.
 *
 * <ul>
 *   <li>Refuses to run (the whole migration rolls back, the application does not start) when two ACTIVE or SUSPENDED
 *       organizations have the same normalized name: V59's unique index would reject them anyway. The error lists them.</li>
 *   <li>Organizations are processed oldest first (created_at, id); the first one gets the plain slug, later ones
 *       {@code -2}, {@code -3}, ... across every status. A slug that already exists is kept and counts as taken.</li>
 * </ul>
 *
 * <p>Runs once. If NameNormalizer ever changes, add a NEW migration that backfills again; this one must not be edited.
 * It uses plain JDBC only: Flyway runs it before the Spring context exists.
 */
public class V58__backfill_organization_slug_and_name_normalized extends BaseJavaMigration {
    /** Java migrations have no file to hash; a constant makes Flyway validate it like a SQL migration. Never change it. */
    @Override public Integer getChecksum() { return 58_001; }

    private record Row(String id, String name, String status, String slug, String normalized) {}

    @Override public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        List<Row> rows = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                 "SELECT id, name, status::text, slug, name_normalized FROM organizations ORDER BY created_at, id")) {
            while (rs.next()) rows.add(new Row(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
        }

        Map<String, List<Row>> live = new LinkedHashMap<>();
        for (Row row : rows) {
            if (row.status().equals("ACTIVE") || row.status().equals("SUSPENDED"))
                live.computeIfAbsent(NameNormalizer.normalize(row.name()), key -> new ArrayList<>()).add(row);
        }
        String conflicts = live.entrySet().stream().filter(e -> e.getValue().size() > 1)
            .map(e -> "  \"" + e.getKey() + "\": " + e.getValue().stream()
                .map(r -> r.id() + " (" + r.status() + ", \"" + r.name() + "\")").collect(Collectors.joining(", ")))
            .collect(Collectors.joining("\n"));
        if (!conflicts.isEmpty()) {
            throw new FlywayException("V58 aborted: ACTIVE or SUSPENDED organizations share a normalized name. "
                + "Rename the newer one of each group by hand, then deploy again.\n" + conflicts);
        }

        Set<String> taken = new HashSet<>();
        for (Row row : rows) if (row.slug() != null) taken.add(row.slug());

        try (PreparedStatement update = connection.prepareStatement(
                 "UPDATE organizations SET slug = ?, name_normalized = ? WHERE id = ?::uuid")) {
            for (Row row : rows) {
                String slug = row.slug();
                if (slug == null) {
                    slug = SlugGenerator.unique(SlugGenerator.base(row.name()), taken::contains);
                    taken.add(slug);
                }
                update.setString(1, slug);
                update.setString(2, row.normalized() != null ? row.normalized() : NameNormalizer.normalize(row.name()));
                update.setString(3, row.id());
                update.addBatch();
            }
            update.executeBatch();
        }
    }
}
