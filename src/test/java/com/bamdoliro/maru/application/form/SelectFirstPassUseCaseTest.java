package com.bamdoliro.maru.application.form;

import com.bamdoliro.maru.domain.form.domain.Form;
import com.bamdoliro.maru.domain.form.domain.type.FormStatus;
import com.bamdoliro.maru.domain.form.domain.type.FormType;
import com.bamdoliro.maru.domain.form.service.AssignExaminationNumberService;
import com.bamdoliro.maru.domain.form.service.CalculateFormScoreService;
import com.bamdoliro.maru.domain.user.domain.User;
import com.bamdoliro.maru.infrastructure.persistence.form.FormRepository;
import com.bamdoliro.maru.infrastructure.persistence.user.UserRepository;
import com.bamdoliro.maru.shared.config.DatabaseClearExtension;
import com.bamdoliro.maru.shared.constants.FixedNumber;
import com.bamdoliro.maru.shared.fixture.FormFixture;
import com.bamdoliro.maru.shared.fixture.UserFixture;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Slf4j
@ActiveProfiles("test")
@ExtendWith(DatabaseClearExtension.class)
@SpringBootTest
class SelectFirstPassUseCaseTest {

    /**
     * 픽스처의 주민등록번호, 성적, 전형 유형을 매번 같게 만들어 실행 결과를 재현 가능하게 한다.
     * 검증 내용은 특정 분포의 숫자가 아니라 선발 인원이므로 시드 값 자체에는 의미가 없다.
     */
    private static final long FIXTURE_SEED = 20261109L;

    @Autowired
    private SelectFirstPassUseCase selectFirstPassUseCase;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FormRepository formRepository;

    @Autowired
    private CalculateFormScoreService calculateFormScoreService;

    @Autowired
    private AssignExaminationNumberService assignExaminationNumberService;

    @BeforeEach
    void setUp() {
        Random random = new Random(FIXTURE_SEED);
        List<User> userList = userRepository.saveAll(
                UserFixture.generateUserList(UserFixture.APPLICANT_COUNT, random)
        );
        List<Form> formList = FormFixture.generateBusanFormList(userList.subList(0, userList.size() / 2), random);
        formList.addAll(FormFixture.generateOtherRegionFormList(userList.subList(userList.size() / 2, userList.size()), random));
        formList.forEach(form -> {
            assignExaminationNumberService.execute(form);
            form.approve();
            calculateFormScoreService.execute(form);
            formRepository.save(form);
        });
    }

    @Test
    void 정상적으로_1차전형_합격자를_선발한다() {
        selectFirstPassUseCase.execute();

        Comparator<Form> compare = Comparator
                .comparing(Form::getType)
                .thenComparing(f -> f.getScore().getFirstRoundScore());

        List<Form> formList = formRepository.findAll()
                .stream()
                .sorted(compare)
                .toList();

        formList.forEach(form -> {
            log.info("====================");
            log.info("id: {}", form.getId());
            log.info("examinationNumber: {}", form.getExaminationNumber());
            log.info("type: {}", form.getType());
            log.info("score: {}", form.getScore().getFirstRoundScore());
            log.info("status: {}", form.getStatus());
        });
        int passedFormCount = (int) formList.stream().filter(Form::isFirstPassedNow).count();
        int totalCount = (int) Math.ceil(FixedNumber.TOTAL * FixedNumber.MULTIPLE);

        System.out.println("=== 1차 합격자 수 디버그 ===");
        System.out.println("총 원서 개수: " + formRepository.findAll().size());
        System.out.println("예상 합격자 수: " + totalCount);
        System.out.println("실제 합격자 수: " + passedFormCount);

        assertEquals(totalCount, passedFormCount);
    }

    @Test
    void 사회통합전형에서_탈락한_지원자는_일반전형으로_전환되지_않고_원래_전형으로_탈락_처리된다() {
        Map<Long, FormType> originalTypes = formRepository.findAll().stream()
                .collect(Collectors.toMap(Form::getId, Form::getType));

        selectFirstPassUseCase.execute();

        List<Form> formList = formRepository.findAll();
        assertTrue(formList.stream().noneMatch(Form::getChangedToRegular));
        assertTrue(formList.stream().allMatch(form -> form.getType() == originalTypes.get(form.getId())));

        List<Form> socialIntegrationFormList = formList.stream()
                .filter(form -> form.getType().isEqualOpportunity() || form.getType().isSocietyDiversity())
                .toList();
        List<Form> rejected = socialIntegrationFormList.stream()
                .filter(form -> !form.isFirstPassedNow())
                .toList();
        assertFalse(rejected.isEmpty());
        assertTrue(rejected.stream().allMatch(form -> form.getStatus() == FormStatus.FIRST_FAILED));
    }
}
