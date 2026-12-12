package uncertaintree.vsum.execution;

import uncertaintree.ocl.MultiModelOclConfiguration;
import uncertaintree.ocl.OclEvaluationResult;
import uncertaintree.ocl.OclEvaluator;
import uncertaintree.vsum.VSUMState;

public class OclEvaluatorAdapter implements VsumStateEvaluator<OclEvaluationResult> {

  private final MultiModelOclConfiguration config;
  private final OclEvaluator oclEvaluator;
  private final int stateIndex;
  private final String[] fileEndingList;

  public OclEvaluatorAdapter(MultiModelOclConfiguration config, OclEvaluator oclEvaluator) {
    this(config, oclEvaluator, 0, new String[0]);
  }

  public OclEvaluatorAdapter(
      MultiModelOclConfiguration config,
      OclEvaluator oclEvaluator,
      int stateIndex,
      String[] fileEndingList) {
    this.config = config;
    this.oclEvaluator = oclEvaluator;
    this.stateIndex = stateIndex;
    this.fileEndingList = fileEndingList;
  }

  @Override
  public OclEvaluationResult evaluate(VsumViewSession session, VSUMState appliedState) {
    return oclEvaluator.evaluate(
        appliedState,
        config.getEcoreFiles(),
        session.getConcreteModelFiles(),
        stateIndex,
        fileEndingList);
  }
}
