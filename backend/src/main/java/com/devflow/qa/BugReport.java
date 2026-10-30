package com.devflow.qa;

import com.devflow.common.Text;
import com.devflow.task.TaskValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** The description of a bug handed to developers from a failed test: what was run, what happened, the evidence. */
final class BugReport {

    private BugReport() {
    }

    /** The test's numbered steps ("1. Open Billing"), for the bug's steps to reproduce. */
    static String steps(TestCase testCase) {
        List<TestStep> steps = testCase.getSteps();
        String list = IntStream.range(0, steps.size())
                .mapToObj(i -> (i + 1) + ". " + steps.get(i).action())
                .collect(Collectors.joining("\n"));
        return testCase.getPreconditions().isEmpty() ? list
                : "Preconditions: " + testCase.getPreconditions() + "\n" + list;
    }

    /** What each step should do, numbered like the steps. */
    static String expected(TestCase testCase) {
        List<TestStep> steps = testCase.getSteps();
        return IntStream.range(0, steps.size())
                .mapToObj(i -> (i + 1) + ". " + steps.get(i).expected())
                .collect(Collectors.joining("\n"));
    }

    static String describe(TestCase testCase, String notes, List<String> linkUrls, int fileCount) {
        List<TestStep> steps = testCase.getSteps();
        String stepList = IntStream.range(0, steps.size())
                .mapToObj(i -> (i + 1) + ". " + steps.get(i).action() + "\n   Expected: " + steps.get(i).expected())
                .collect(Collectors.joining("\n"));

        List<String> parts = new ArrayList<>();
        parts.add("Found by test case " + testCase.getKey() + " “" + testCase.getTitle() + "”.");
        if (!testCase.getPreconditions().isEmpty()) {
            parts.add("Preconditions: " + testCase.getPreconditions());
        }
        parts.add("Steps:\n" + stepList);
        parts.add("Actual result:\n" + notes);
        if (!linkUrls.isEmpty()) {
            parts.add("Evidence links:\n" + linkUrls.stream().map(url -> "- " + url).collect(Collectors.joining("\n")));
        }
        if (fileCount > 0) {
            parts.add(fileCount + " evidence " + (fileCount == 1 ? "file is" : "files are") + " attached to the "
                    + testCase.getKey() + " result in the QA Center.");
        }
        return Text.truncate(String.join("\n\n", parts), TaskValidator.DESCRIPTION_MAX);
    }
}
