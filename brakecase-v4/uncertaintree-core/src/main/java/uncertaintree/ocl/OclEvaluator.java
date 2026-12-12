package uncertaintree.ocl;

import java.nio.file.Path;
import java.util.List;
import uncertaintree.vsum.VSUMState;

public interface OclEvaluator {
  OclEvaluationResult evaluate(
      VSUMState state,
      List<Path> ecoreFiles,
      List<Path> modelFiles,
      int stateIndex,
      String[] fileEndingList);
}
