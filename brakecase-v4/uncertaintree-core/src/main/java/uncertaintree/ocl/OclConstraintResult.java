package uncertaintree.ocl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class OclConstraintResult {

    private String name;
    private boolean success;
    private boolean satisfied;
    private List<String> warnings;
    private List<OclErrorDetail> errors;

    public OclConstraintResult() {
    }

        public OclConstraintResult(
            String name,
            boolean success,
            boolean satisfied,
            List<String> warnings,
            List<OclErrorDetail> errors) {
        this.name = name;
        this.success = success;
        this.satisfied = satisfied;
        this.warnings = warnings;
        this.errors = errors;
    }

    public String getName() {
        return name;
    }

    public boolean isSuccess() {
        return success;
    }

    public boolean isSatisfied() {
        return satisfied;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public List<OclErrorDetail> getErrors() {
        return errors == null ? List.of() : errors;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public void setSatisfied(boolean satisfied) {
        this.satisfied = satisfied;
    }

    public void setWarnings(List<String> warnings) {
        this.warnings = warnings;
    }

    public void setErrors(List<OclErrorDetail> errors) {
        this.errors = errors;
    }

    @Override
    public String toString() {
        return "OclConstraintResult{" +
                "name='" + name + '\'' +
                ", success=" + success +
                ", satisfied=" + satisfied +
                ", warnings=" + warnings +
                ", errors=" + getErrors() +
                '}';
    }
}