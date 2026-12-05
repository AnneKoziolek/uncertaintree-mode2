package uncertaintree.ocl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class OclErrorDetail {

    private int line;
    private int column;
    private String message;

    public OclErrorDetail() {
    }

    public OclErrorDetail(int line, int column, String message) {
        this.line = line;
        this.column = column;
        this.message = message;
    }

    public int getLine() {
        return line;
    }

    public void setLine(int line) {
        this.line = line;
    }

    public int getColumn() {
        return column;
    }

    public void setColumn(int column) {
        this.column = column;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    @Override
    public String toString() {
        return "OclErrorDetail{" +
                "line=" + line +
                ", column=" + column +
                ", message='" + message + '\'' +
                '}';
    }
}