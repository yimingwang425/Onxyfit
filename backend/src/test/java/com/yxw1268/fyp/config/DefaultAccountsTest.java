package com.yxw1268.fyp.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Test;

/** The accounts that come with the generated schema have public passwords: production must not let them in. */
class DefaultAccountsTest {

    @Test
    void theDefaultAccountsAreSwitchedOffInProduction() throws Exception {
        assertThat(activated("prod")).isZero();
        assertThat(activated("dev")).isEqualTo(2);
    }

    private static int activated(String context) throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:h2:mem:admin_" + context + ";MODE=LEGACY", "sa", "")) {
            var db = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
            new Liquibase("config/liquibase/master.xml", new ClassLoaderResourceAccessor(), db).update(new Contexts(context));
            try (ResultSet r = c.createStatement().executeQuery("select count(*) from jhi_user where activated = true")) {
                r.next();
                return r.getInt(1);
            }
        }
    }
}
