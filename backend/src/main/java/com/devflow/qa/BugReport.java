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
