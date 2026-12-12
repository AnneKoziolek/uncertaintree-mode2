package uncertaintree.ocl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class OclEvaluationResult {

    private boolean success;
    private List<OclConstraintResult> constraints;

    public OclEvaluationResult() {
    }

    public OclEvaluationResult(boolean success, List<OclConstraintResult> constraints) {
        this.success = success;
        this.constraints = constraints;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public List<OclConstraintResult> getConstraints() {
        return constraints;
    }

    public void setConstraints(List<OclConstraintResult> constraints) {
        this.constraints = constraints;
    }

    public boolean isGloballyConsistent() {
        if (!success || constraints == null) {
            return false;
        }
        return constraints.stream().allMatch(OclConstraintResult::isSatisfied);
    }

    public List<OclConstraintResult> getViolatedConstraints() {
        if (constraints == null) {
            return List.of();
        }
        return constraints.stream()
                .filter(c -> !c.isSatisfied())
                .toList();
    }

    @Override
    public String toString() {
        return "OclEvaluationResult{" +
                "success=" + success +
                ", constraints=" + constraints +
                '}';
    }
}