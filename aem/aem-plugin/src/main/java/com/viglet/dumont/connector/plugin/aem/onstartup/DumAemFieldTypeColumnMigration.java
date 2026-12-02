/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.viglet.dumont.connector.plugin.aem.onstartup;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.Optional;

import javax.sql.DataSource;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * Turns {@code aem_attribute_specification.type} into a plain VARCHAR when
 * Hibernate {@code ddl-auto} created it as a native ENUM.
 * <p>
 * Hibernate creates an {@code @Enumerated(STRING)} column as an ENUM of the
 * enum's values at creation time and {@code update} never alters it, so a value
 * added to Turing's {@code TurSEFieldType} later (e.g. {@code DATE_RANGE}) is
 * rejected: "Value not permitted for column ('ARRAY', 'BOOL', ...)". This runs
 * on every startup, keeping the data: a new database is converted right after
 * Hibernate creates it, and an existing one on its next start. (Mapping the
 * column as VARCHAR in the entity is not enough: Hibernate then adds a CHECK
 * constraint with the same list.) Runs before the first-time import
 * ({@link DumAemOnStartupJpa}).
 *
 * @since 2026.2.22
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DumAemFieldTypeColumnMigration implements ApplicationRunner {
    static final String TABLE = "aem_attribute_specification";
    static final String COLUMN = "type";

    private final DataSource dataSource;

    public DumAemFieldTypeColumnMigration(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        migrate();
    }

    /** @return true when the column was converted */
    boolean migrate() {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT);
            Optional<String[]> enumColumn = findEnumColumn(connection, product);
            if (enumColumn.isEmpty()) {
                return false;
            }
            String table = enumColumn.get()[0];
            String column = enumColumn.get()[1];
            String alter;
            if (product.contains("h2")) {
                alter = "ALTER TABLE \"%s\" ALTER COLUMN \"%s\" VARCHAR(50)".formatted(table, column);
            } else if (product.contains("mysql") || product.contains("mariadb")) {
                alter = "ALTER TABLE `%s` MODIFY `%s` VARCHAR(50)".formatted(table, column);
            } else {
                log.warn("Column {}.{} is an ENUM on {}: change it to VARCHAR(50) manually, otherwise new "
                        + "Turing field types (e.g. DATE_RANGE) cannot be saved.", table, column, product);
                return false;
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute(alter);
            }
            log.info("Converted {}.{} from ENUM to VARCHAR(50) so new Turing field types can be saved.",
                    table, column);
            return true;
        } catch (SQLException e) {
            log.error("Could not check or convert {}.{}: {}", TABLE, COLUMN, e.getMessage(), e);
            return false;
        }
    }

    /** The column's real (table, column) names when it exists and is a native ENUM. */
    private static Optional<String[]> findEnumColumn(Connection connection, String product) throws SQLException {
        String schemaFilter = product.contains("mysql") || product.contains("mariadb")
                ? "TABLE_SCHEMA = DATABASE()"
                : "TABLE_SCHEMA = CURRENT_SCHEMA";
        String sql = "SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS "
                + "WHERE " + schemaFilter + " AND UPPER(TABLE_NAME) = ? AND UPPER(COLUMN_NAME) = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, TABLE.toUpperCase(Locale.ROOT));
            statement.setString(2, COLUMN.toUpperCase(Locale.ROOT));
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next() && "enum".equalsIgnoreCase(resultSet.getString("DATA_TYPE"))) {
                    return Optional.of(new String[] { resultSet.getString("TABLE_NAME"),
                            resultSet.getString("COLUMN_NAME") });
                }
            }
        } catch (SQLException e) {
            // Databases without INFORMATION_SCHEMA.COLUMNS (or CURRENT_SCHEMA) are left alone.
            log.debug("Skipping {}.{} type check: {}", TABLE, COLUMN, e.getMessage());
        }
        return Optional.empty();
    }
}
