package io.osvaldas.backoffice.domain.postpones

import static io.osvaldas.api.loans.Status.CLOSED
import static io.osvaldas.api.loans.Status.NOT_EVALUATED
import static io.osvaldas.api.loans.Status.OPEN
import static io.osvaldas.api.loans.Status.REJECTED

import org.springframework.context.ApplicationEventPublisher

import io.osvaldas.api.exceptions.BadRequestException
import io.osvaldas.backoffice.AbstractSpec
import io.osvaldas.backoffice.domain.loans.LoanService
import io.osvaldas.backoffice.infra.configuration.PropertiesConfig
import io.osvaldas.backoffice.repositories.entities.Loan
import io.osvaldas.backoffice.repositories.entities.LoanPostpone
import spock.lang.Subject

class PostponeServiceSpec extends AbstractSpec {

    LoanService loanService = Mock()

    PropertiesConfig config = Stub {
        interestIncrementFactor >> 1.5
        postponeDays >> 7
    }

    ApplicationEventPublisher eventPublisher = Mock()

    @Subject
    PostponeService postponeService = new PostponeService(loanService, config, eventPublisher)

    void 'should add a postpone with interest #interestRate when the loan was postponed #earlier times before'() {
        given:
            loanService.getLoanForUpdate(LOAN_ID) >> loan
        and:
            earlier.times { postponeService.postponeLoan(LOAN_ID, null) }
        when:
            LoanPostpone loanPostpone = postponeService.postponeLoan(LOAN_ID, null)
        then:
            loanPostpone.interestRate == interestRate
            loanPostpone.returnDate == loan.returnDate.plusWeeks(earlier + 1)
        and:
            loan.loanPostpones.size() == earlier + 1
        where:
            earlier || interestRate
            0       || 15.00
            1       || 22.50
    }

    void 'should not postpone a loan that is #status'() {
        given:
            Loan closedLoan = buildLoan(100.0, status)
            loanService.getLoanForUpdate(LOAN_ID) >> closedLoan
        when:
            postponeService.postponeLoan(LOAN_ID, null)
        then:
            BadRequestException e = thrown()
            e.message == LOAN_NOT_OPEN
        and:
            closedLoan.loanPostpones.empty
        where:
            status << [NOT_EVALUATED, REJECTED, CLOSED]
    }

    void 'should postpone once when the same key is sent twice'() {
        given:
            loanService.getLoanForUpdate(LOAN_ID) >> loan
        when:
            LoanPostpone first = postponeService.postponeLoan(LOAN_ID, 'a')
            LoanPostpone repeated = postponeService.postponeLoan(LOAN_ID, 'a')
        then:
            1 * eventPublisher.publishEvent(new LoanPostponedEvent())
        and:
            repeated.is(first)
            loan.loanPostpones*.interestRate == [15.00]
    }

    void 'should return the first postpone of the key when the loan is #status since'() {
        given:
            loanService.getLoanForUpdate(LOAN_ID) >> loan
        and:
            LoanPostpone first = postponeService.postponeLoan(LOAN_ID, 'a')
            postponeService.postponeLoan(LOAN_ID, 'b')
            loan.status = status
        expect:
            postponeService.postponeLoan(LOAN_ID, 'a').is(first)
            loan.loanPostpones.size() == 2
        where:
            status << [OPEN, CLOSED]
    }

}
