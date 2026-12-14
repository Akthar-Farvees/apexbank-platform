package lk.apexbank.loan.api.dto;

import java.util.List;
import lk.apexbank.loan.domain.Loan;
import org.springframework.data.domain.Page;

public record LoanPage(List<LoanResponse> content, int page, int size, long totalElements, int totalPages) {

    public static LoanPage of(Page<Loan> page) {
        return new LoanPage(page.getContent().stream().map(LoanResponse::of).toList(), page.getNumber(),
                page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
