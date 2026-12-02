package com.viglet.dumont.connector.plugin.aem.onstartup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DumAemFieldTypeColumnMigration")
class DumAemFieldTypeColumnMigrationTest {

    private JdbcDataSource dataSource;

    @BeforeEach
    void setUp() {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    @Test
    @DisplayName("converts the ENUM column an older ddl-auto created, keeping its data, so DATE_RANGE fits")
    void convertsEnumColumnToVarchar() throws SQLException {
        // As Hibernate 6 ddl-auto created it before DATE_RANGE existed.
        execute("CREATE TABLE \"aem_attribute_specification\" (\"id\" VARCHAR(255) PRIMARY KEY, "
                + "\"type\" ENUM('ARRAY','BOOL','CURRENCY','DATE','DOUBLE','FLOAT','INT','LONG','STRING','TEXT'))");
        execute("INSERT INTO \"aem_attribute_specification\" VALUES ('1', 'DATE')");
        assertThrows(SQLException.class,
                () -> execute("INSERT INTO \"aem_attribute_specification\" VALUES ('2', 'DATE_RANGE')"),
                "precondition: the ENUM rejects DATE_RANGE");

        DumAemFieldTypeColumnMigration migration = new DumAemFieldTypeColumnMigration(dataSource);

        assertTrue(migration.migrate());
        execute("INSERT INTO \"aem_attribute_specification\" VALUES ('2', 'DATE_RANGE')");
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT \"type\" FROM \"aem_attribute_specification\" ORDER BY \"id\"")) {
            rows.next();
            assertEquals("DATE", rows.getString(1), "existing values are kept");
            rows.next();
            assertEquals("DATE_RANGE", rows.getString(1));
        }
        assertFalse(migration.migrate(), "a VARCHAR column is left alone");
    }

    @Test
    @DisplayName("does nothing when the table does not exist yet")
    void ignoresMissingTable() {
        assertFalse(new DumAemFieldTypeColumnMigration(dataSource).migrate());
    }
}
