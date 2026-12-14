package lk.apexbank.loan.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** The reasons as comma-separated names. */
@Converter
public class DecisionReasonsConverter implements AttributeConverter<List<DecisionReason>, String> {

    @Override
    public String convertToDatabaseColumn(List<DecisionReason> reasons) {
        return reasons.stream().map(Enum::name).collect(Collectors.joining(","));
    }

    @Override
    public List<DecisionReason> convertToEntityAttribute(String column) {
        return column.isEmpty() ? List.of()
                : Arrays.stream(column.split(",")).map(DecisionReason::valueOf).toList();
    }
}
