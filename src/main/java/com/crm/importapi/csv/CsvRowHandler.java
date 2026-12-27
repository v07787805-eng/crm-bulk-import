
package com.crm.importapi.csv;

import org.apache.commons.csv.CSVRecord;

import java.util.List;

@FunctionalInterface
public interface CsvRowHandler {

    void handle(
            long rowNumber,
            List<String> headers,
            CSVRecord record
    );
}
