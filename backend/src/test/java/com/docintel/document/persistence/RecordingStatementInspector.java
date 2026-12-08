package com.docintel.document.persistence;

import java.util.ArrayList;
import java.util.List;
import org.hibernate.resource.jdbc.spi.StatementInspector;

/** Registra las sentencias SQL que prepara Hibernate, para comprobar qué tablas lee cada búsqueda. */
public class RecordingStatementInspector implements StatementInspector {

    private static final List<String> STATEMENTS = new ArrayList<>();

    @Override
    public String inspect(String sql) {
        synchronized (STATEMENTS) {
            STATEMENTS.add(sql);
        }
        return sql;
    }

    static List<String> statements() {
        synchronized (STATEMENTS) {
            return List.copyOf(STATEMENTS);
        }
    }

    static void clear() {
        synchronized (STATEMENTS) {
            STATEMENTS.clear();
        }
    }
}
