package com.jobtracker.labels.report;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

final class LabelCsv {

    static final List<String> HEADER = List.of("posting_id", "company", "title", "role_family", "seniority");
    private static final String BYTE_ORDER_MARK = "﻿";

    private LabelCsv() {
    }

    static List<Row> read(Path csv) throws IOException {
        List<List<String>> table = CsvRows.read(csv);
        if (table.isEmpty()) {
            throw new IllegalArgumentException(csv + " is empty");
        }
        List<String> header = new ArrayList<>(table.getFirst());
        header.set(0, header.getFirst().replace(BYTE_ORDER_MARK, ""));
        if (header.size() < HEADER.size() || !header.subList(0, HEADER.size()).equals(HEADER)) {
            throw new IllegalArgumentException(csv + " must start with the columns " + String.join(",", HEADER));
        }
        List<Row> rows = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        for (int index = 1; index < table.size(); index++) {
            List<String> cells = table.get(index);
            int line = index + 1;
            if (cells.size() < HEADER.size()) {
                throw invalid(csv, line, "has %d columns, expected at least %d".formatted(cells.size(), HEADER.size()));
            }
            long id;
            try {
                id = Long.parseLong(cells.get(0).strip());
            } catch (NumberFormatException e) {
                throw invalid(csv, line, "posting_id \"%s\" is not a number".formatted(cells.get(0)));
            }
            if (!ids.add(id)) {
                throw invalid(csv, line, "repeats posting_id " + id);
            }
            String title = cells.get(2).strip();
            Optional<RoleFamily> family = label(RoleFamily.class, cells.get(3), csv, line);
            Optional<Seniority> seniority = label(Seniority.class, cells.get(4), csv, line);
            if (title.isEmpty() && (family.isPresent() || seniority.isPresent())) {
                throw invalid(csv, line, "has labels but no title");
            }
            String notes = cells.size() > 5 ? cells.get(5).strip() : "";
            rows.add(new Row(line, id, cells.get(1).strip(), title, family, seniority, notes));
        }
        return rows;
    }

    private static <E extends Enum<E>> Optional<E> label(Class<E> type, String value, Path csv, int line) {
        String text = value.strip();
        if (text.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Enum.valueOf(type, text.toUpperCase(Locale.ROOT).replace(' ', '_')));
        } catch (IllegalArgumentException e) {
            throw invalid(csv, line, "%s is not a %s".formatted(text, type.getSimpleName()));
        }
    }

    private static IllegalArgumentException invalid(Path csv, int line, String problem) {
        return new IllegalArgumentException("%s line %d %s".formatted(csv, line, problem));
    }

    record Row(int line, long id, String company, String title, Optional<RoleFamily> family,
               Optional<Seniority> seniority, String notes) {

        boolean unlabeled() {
            return family.isEmpty() && seniority.isEmpty();
        }
    }
}
