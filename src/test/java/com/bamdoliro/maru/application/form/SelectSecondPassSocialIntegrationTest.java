package com.bamdoliro.maru.application.form;

import com.bamdoliro.maru.domain.form.domain.Form;
import com.bamdoliro.maru.domain.form.domain.type.FormStatus;
import com.bamdoliro.maru.domain.form.domain.type.FormType;
import com.bamdoliro.maru.domain.form.domain.value.Score;
import com.bamdoliro.maru.infrastructure.persistence.form.FormRepository;
import com.bamdoliro.maru.shared.fixture.FormFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class SelectSecondPassSocialIntegrationTest {

    private FormRepository formRepository;
    private SelectSecondPassUseCase selectSecondPassUseCase;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        formRepository = mock(FormRepository.class);
        selectSecondPassUseCase = new SelectSecondPassUseCase(formRepository);

        given(formRepository.findByStatus(FormStatus.FIRST_PASSED)).willReturn(List.of());
        given(formRepository.findFirstPassedRegularForm()).willReturn(List.of());
        given(formRepository.findFirstPassedSupernumeraryForm()).willReturn(List.of());
    }

    @Test
    void 기회균등이_미달이면_사회다양성이_더_선발된다() {
        // 사회통합 정원 17 (배수 없음) -> 기본 9 / 8
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 5);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 40);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectSecondPassUseCase.execute();

        assertEquals(5, countPassed(equalOpportunity));
        assertEquals(12, countPassed(societyDiversity));
    }

    @Test
    void 사회다양성이_미달이면_기회균등이_더_선발된다() {
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 40);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 5);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectSecondPassUseCase.execute();

        assertEquals(12, countPassed(equalOpportunity));
        assertEquals(5, countPassed(societyDiversity));
    }

    @Test
    void 양쪽_모두_정원_이상이면_반반으로_선발된다() {
        // 정원이 홀수(17)라 반올림한 1명은 기회균등에 배정된다.
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 30);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 30);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectSecondPassUseCase.execute();

        assertEquals(9, countPassed(equalOpportunity));
        assertEquals(8, countPassed(societyDiversity));
    }

    @Test
    void 사회통합_지원자가_없어_정원이_0이어도_정상_처리된다() {
        given(formRepository.findFirstPassedSpecialForm()).willReturn(List.of());

        assertDoesNotThrow(() -> selectSecondPassUseCase.execute());
    }

    @Test
    void 선발_인원이_0이면_전원에게_불합격_처리를_적용한다() {
        List<Form> formList = createForms(FormType.REGULAR, 3);

        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(
                selectSecondPassUseCase, "processForms", formList, 0, (Consumer<Form>) Form::fail
        ));
        assertTrue(formList.stream().allMatch(form -> form.getStatus() == FormStatus.FAILED));
    }

    @Test
    void 기회균등_탈락자도_순위가_높으면_사회다양성_정원으로_합격한다() {
        // 2차 순위는 자기주도학습+인성 점수 합이 먼저다. 기회균등 9명 우선선발, 탈락 5명이 사회다양성 30명과 8자리를 놓고 경쟁
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 14, 60.0);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 30, 40.0);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectSecondPassUseCase.execute();

        assertEquals(14, countPassed(equalOpportunity));
        assertEquals(3, countPassed(societyDiversity));
        // 사회다양성 탈락 27명은 일반전형으로 전환되지 않고 불합격 처리만 된다.
        assertFailedWithoutTypeChange(societyDiversity.subList(3, 30), FormType.MULTICULTURAL);
        assertEquals(0, countChangedToRegular(equalOpportunity) + countChangedToRegular(societyDiversity));
        assertTrue(equalOpportunity.stream().allMatch(form -> form.getType() == FormType.NATIONAL_BASIC_LIVING));
    }

    @Test
    void 기회균등_탈락자가_사회다양성_정원에서도_밀리면_전형_전환_없이_불합격한다() {
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 30, 40.0);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 30, 60.0);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectSecondPassUseCase.execute();

        assertEquals(9, countPassed(equalOpportunity));
        assertEquals(8, countPassed(societyDiversity));
        assertFailedWithoutTypeChange(equalOpportunity.subList(9, 30), FormType.NATIONAL_BASIC_LIVING);
        assertFailedWithoutTypeChange(societyDiversity.subList(8, 30), FormType.MULTICULTURAL);
    }

    @Test
    void 사회다양성이_미달이어도_기회균등_탈락자를_합쳐_사회통합_정원을_넘지_않는다() {
        // 배정: 기회균등 12 / 사회다양성 5
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 40, 60.0);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 5, 40.0);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectSecondPassUseCase.execute();

        assertEquals(17, countPassed(equalOpportunity) + countPassed(societyDiversity));
    }

    @Test
    void 사회통합전형이_10명_미달이면_일반전형_정원은_미달_인원의_절반인_5명만_늘어난다() {
        // 사회통합 1차 합격자 7명 -> 미달 10명, 일반전형 16 + 5 = 21명 (기존 방식이면 26명)
        givenSpecialForms(createForms(FormType.NATIONAL_BASIC_LIVING, 4), createForms(FormType.MULTICULTURAL, 3));
        List<Form> regular = givenRegularForms(50);

        selectSecondPassUseCase.execute();

        assertEquals(21, countPassed(regular));
    }

    @Test
    void 사회통합전형_미달_인원이_홀수면_절반을_버림한_인원만_이월된다() {
        // 사회통합 1차 합격자 10명 -> 미달 7명, 일반전형 16 + 3 = 19명
        givenSpecialForms(createForms(FormType.NATIONAL_BASIC_LIVING, 5), createForms(FormType.MULTICULTURAL, 5));
        List<Form> regular = givenRegularForms(50);

        selectSecondPassUseCase.execute();

        assertEquals(19, countPassed(regular));
    }

    @Test
    void 사회통합전형_미달이_없으면_일반전형_정원은_그대로다() {
        givenSpecialForms(createForms(FormType.NATIONAL_BASIC_LIVING, 30), createForms(FormType.MULTICULTURAL, 30));
        List<Form> regular = givenRegularForms(50);

        selectSecondPassUseCase.execute();

        assertEquals(16, countPassed(regular));
    }

    @Test
    void 사회통합전형이_미달이어도_사회통합_지원자는_모두_합격한다() {
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 4);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 3);
        givenSpecialForms(equalOpportunity, societyDiversity);
        givenRegularForms(50);

        selectSecondPassUseCase.execute();

        assertEquals(4, countPassed(equalOpportunity));
        assertEquals(3, countPassed(societyDiversity));
    }

    private List<Form> givenRegularForms(int size) {
        List<Form> regular = createForms(FormType.REGULAR, size, 150.0);
        given(formRepository.findFirstPassedRegularForm()).willReturn(regular);
        return regular;
    }

    private void givenSpecialForms(List<Form> equalOpportunity, List<Form> societyDiversity) {
        List<Form> special = new ArrayList<>(equalOpportunity);
        special.addAll(societyDiversity);
        given(formRepository.findFirstPassedSpecialForm()).willReturn(special);
    }

    private List<Form> createForms(FormType type, int size) {
        return createForms(type, size, 50.0);
    }

    /**
     * secondRoundTop: 첫 원서의 자기주도학습+인성 점수 합. 이후 원서는 0.5점씩 낮아진다.
     */
    private List<Form> createForms(FormType type, int size, double secondRoundTop) {
        return IntStream.range(0, size)
                .mapToObj(i -> {
                    Form form = FormFixture.createForm(type);
                    ReflectionTestUtils.setField(form, "id", nextId++);
                    form.firstPass();
                    form.updateScore(new Score(130.0 - i * 0.5, 0));
                    double secondRound = secondRoundTop - i * 0.5;
                    form.getScore().updateSecondRoundScore(secondRound * 0.6, secondRound * 0.4);
                    return form;
                })
                .toList();
    }

    private long countPassed(List<Form> formList) {
        return formList.stream()
                .filter(form -> form.getStatus() == FormStatus.PASSED)
                .count();
    }

    private static void assertFailedWithoutTypeChange(List<Form> formList, FormType originalType) {
        assertTrue(formList.stream().allMatch(form ->
                form.getStatus() == FormStatus.FAILED
                        && form.getType() == originalType
                        && !form.getChangedToRegular()
        ));
    }

    private long countChangedToRegular(List<Form> formList) {
        return formList.stream()
                .filter(Form::getChangedToRegular)
                .count();
    }
}
