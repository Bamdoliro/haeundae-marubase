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

class SelectFirstPassSocialIntegrationTest {

    private FormRepository formRepository;
    private SelectFirstPassUseCase selectFirstPassUseCase;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        formRepository = mock(FormRepository.class);
        selectFirstPassUseCase = new SelectFirstPassUseCase(formRepository);

        given(formRepository.findApprovedRegularForm()).willReturn(List.of());
        given(formRepository.findApprovedSupernumeraryForm()).willReturn(List.of());
    }

    @Test
    void 기회균등이_미달이면_사회다양성이_더_선발된다() {
        // 사회통합 정원 17 x 1.5 = 25.5 -> 26명, 기본 13 / 13
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 10);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 50);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectFirstPassUseCase.execute();

        assertEquals(10, countFirstPassed(equalOpportunity));
        assertEquals(16, countFirstPassed(societyDiversity));
    }

    @Test
    void 사회다양성이_미달이면_기회균등이_더_선발된다() {
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 50);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 10);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectFirstPassUseCase.execute();

        assertEquals(16, countFirstPassed(equalOpportunity));
        assertEquals(10, countFirstPassed(societyDiversity));
    }

    @Test
    void 양쪽_모두_정원_이상이면_반반으로_선발된다() {
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 40);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 40);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectFirstPassUseCase.execute();

        assertEquals(13, countFirstPassed(equalOpportunity));
        assertEquals(13, countFirstPassed(societyDiversity));
    }

    @Test
    void 사회통합_지원자가_없어_정원이_0이어도_정상_처리된다() {
        given(formRepository.findApprovedSpecialForm()).willReturn(List.of());

        assertDoesNotThrow(() -> selectFirstPassUseCase.execute());
    }

    @Test
    void 선발_인원이_0이면_전원에게_탈락_처리를_적용한다() {
        List<Form> formList = createForms(FormType.REGULAR, 3);

        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(
                selectFirstPassUseCase, "processForms", formList, 0, (Consumer<Form>) Form::firstFail
        ));
        assertTrue(formList.stream().allMatch(form -> form.getStatus() == FormStatus.FIRST_FAILED));
    }

    @Test
    void 기회균등_탈락자도_점수가_높으면_사회다양성_정원으로_합격한다() {
        // 기회균등 13명 우선선발, 탈락 7명(143.5~140.5점)이 사회다양성 40명(130~110.5점)과 13자리를 놓고 경쟁
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 20, 150.0);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 40, 130.0);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectFirstPassUseCase.execute();

        assertEquals(20, countFirstPassed(equalOpportunity));
        assertEquals(6, countFirstPassed(societyDiversity));
        // 사회다양성 정원으로 합격해도 원래 전형은 그대로 유지한다.
        assertTrue(equalOpportunity.stream().allMatch(form -> form.getType() == FormType.NATIONAL_BASIC_LIVING));
        // 사회다양성 탈락 34명은 일반전형으로 전환되지 않고 탈락 처리만 된다.
        List<Form> societyDiversityRejected = societyDiversity.subList(6, 40);
        assertFailedWithoutTypeChange(societyDiversityRejected, FormType.MULTICULTURAL);
        assertEquals(0, countChangedToRegular(equalOpportunity) + countChangedToRegular(societyDiversity));
    }

    @Test
    void 기회균등_탈락자가_사회다양성_정원에서도_밀리면_전형_전환_없이_탈락한다() {
        // 기회균등 탈락 27명(87~61점)은 사회다양성 상위 13명(130~124점)에 밀린다.
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 40, 100.0, 1.0);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 40, 130.0);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectFirstPassUseCase.execute();

        assertEquals(13, countFirstPassed(equalOpportunity));
        assertEquals(13, countFirstPassed(societyDiversity));
        assertFailedWithoutTypeChange(equalOpportunity.subList(13, 40), FormType.NATIONAL_BASIC_LIVING);
        assertFailedWithoutTypeChange(societyDiversity.subList(13, 40), FormType.MULTICULTURAL);
    }

    @Test
    void 사회다양성이_미달이어도_기회균등_탈락자를_합쳐_사회통합_정원을_넘지_않는다() {
        // 배정: 기회균등 16 / 사회다양성 10, 기회균등 탈락 44명은 사회다양성 10명과 10자리를 놓고 경쟁
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 60, 150.0);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 10, 100.0);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectFirstPassUseCase.execute();

        assertEquals(26, countFirstPassed(equalOpportunity) + countFirstPassed(societyDiversity));
        assertEquals(26, countFirstPassed(equalOpportunity));
        assertEquals(0, countFirstPassed(societyDiversity));
    }

    @Test
    void 기회균등_우선선발에서도_마지막_합격자와_동점이면_모두_합격한다() {
        // 기회균등 16명: 12명은 150~139점, 13~15번째는 120점 동점, 16번째는 110점
        List<Form> equalOpportunity = new ArrayList<>(createForms(FormType.NATIONAL_BASIC_LIVING, 12, 150.0, 1.0));
        equalOpportunity.addAll(createForms(FormType.NATIONAL_BASIC_LIVING, 3, 120.0, 0.0));
        equalOpportunity.addAll(createForms(FormType.NATIONAL_BASIC_LIVING, 1, 110.0));
        // 사회다양성 상위 13명은 130~124점이라 기회균등 탈락자(110점)는 사회다양성에서도 밀린다.
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 40, 130.0);
        givenSpecialForms(equalOpportunity, societyDiversity);

        selectFirstPassUseCase.execute();

        assertTrue(equalOpportunity.subList(0, 15).stream()
                .allMatch(form -> form.getStatus() == FormStatus.FIRST_PASSED && !form.getChangedToRegular()));
        assertFailedWithoutTypeChange(equalOpportunity.subList(15, 16), FormType.NATIONAL_BASIC_LIVING);
        assertEquals(13, countFirstPassed(societyDiversity));
    }

    @Test
    void 사회통합전형이_10명_미달이면_일반전형_정원은_미달_인원의_절반인_5명만_늘어난다() {
        // 사회통합 지원자 7명 -> 미달 10명, 일반전형 이월 5명
        // 일반전형: (16 + 5) x 1.5 = 31.5 -> 32명 (미달분 전체를 이월하던 기존 방식이면 (16 + 10) x 1.5 = 39명)
        givenSpecialForms(createForms(FormType.NATIONAL_BASIC_LIVING, 4), createForms(FormType.MULTICULTURAL, 3));
        List<Form> regular = givenRegularForms(50);

        selectFirstPassUseCase.execute();

        assertEquals(32, countFirstPassed(regular));
    }

    @Test
    void 사회통합전형_미달_인원이_홀수면_절반을_버림한_인원만_이월된다() {
        // 사회통합 지원자 10명 -> 미달 7명, 일반전형 이월 3명
        // 일반전형: (16 + 3) x 1.5 = 28.5 -> 29명
        givenSpecialForms(createForms(FormType.NATIONAL_BASIC_LIVING, 5), createForms(FormType.MULTICULTURAL, 5));
        List<Form> regular = givenRegularForms(50);

        selectFirstPassUseCase.execute();

        assertEquals(29, countFirstPassed(regular));
    }

    @Test
    void 사회통합전형_미달이_없으면_일반전형_정원은_그대로다() {
        // 일반전형: 16 x 1.5 = 24명
        givenSpecialForms(createForms(FormType.NATIONAL_BASIC_LIVING, 40), createForms(FormType.MULTICULTURAL, 40));
        List<Form> regular = givenRegularForms(50);

        selectFirstPassUseCase.execute();

        assertEquals(24, countFirstPassed(regular));
    }

    @Test
    void 사회통합전형이_미달이어도_사회통합_지원자는_모두_합격한다() {
        List<Form> equalOpportunity = createForms(FormType.NATIONAL_BASIC_LIVING, 4);
        List<Form> societyDiversity = createForms(FormType.MULTICULTURAL, 3);
        givenSpecialForms(equalOpportunity, societyDiversity);
        givenRegularForms(50);

        selectFirstPassUseCase.execute();

        assertEquals(4, countFirstPassed(equalOpportunity));
        assertEquals(3, countFirstPassed(societyDiversity));
    }

    private List<Form> givenRegularForms(int size) {
        List<Form> regular = createForms(FormType.REGULAR, size, 200.0);
        given(formRepository.findApprovedRegularForm()).willReturn(regular);
        return regular;
    }

    private void givenSpecialForms(List<Form> equalOpportunity, List<Form> societyDiversity) {
        List<Form> special = new ArrayList<>(equalOpportunity);
        special.addAll(societyDiversity);
        given(formRepository.findApprovedSpecialForm()).willReturn(special);
    }

    private List<Form> createForms(FormType type, int size) {
        return createForms(type, size, 130.0);
    }

    private List<Form> createForms(FormType type, int size, double topScore) {
        return createForms(type, size, topScore, 0.5);
    }

    private List<Form> createForms(FormType type, int size, double topScore, double step) {
        return IntStream.range(0, size)
                .mapToObj(i -> {
                    Form form = FormFixture.createForm(type);
                    ReflectionTestUtils.setField(form, "id", nextId++);
                    form.approve();
                    form.payFee();
                    form.updateScore(new Score(topScore - i * step, 0));
                    return form;
                })
                .toList();
    }

    private long countFirstPassed(List<Form> formList) {
        return formList.stream()
                .filter(form -> form.getStatus() == FormStatus.FIRST_PASSED)
                .count();
    }

    private static void assertFailedWithoutTypeChange(List<Form> formList, FormType originalType) {
        assertTrue(formList.stream().allMatch(form ->
                form.getStatus() == FormStatus.FIRST_FAILED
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
