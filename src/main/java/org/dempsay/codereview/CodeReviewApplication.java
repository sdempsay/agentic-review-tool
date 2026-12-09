package org.dempsay.codereview;

import org.dempsay.codereview.cli.CodeReviewCommand;
import org.dempsay.codereview.support.FailureCapture;
import picocli.CommandLine;

/**
 * Entry point for the code-review CLI.
 * 
 * @since 1.0.0
 * @author Shawn Dempsay {@literal <shawn@dempsay.org>}
 */
public final class CodeReviewApplication {

  private CodeReviewApplication() {
  }

  /**
   * Runs the code-review CLI and exits with the command status code.
   * 
   * @param args the args
   * @since 1.0.0
 */
  public static void main(final String[] args) {
    final CommandLine commandLine = new CommandLine(new CodeReviewCommand());
    hideGenerateCompletionHelp(commandLine);
    commandLine.setExecutionExceptionHandler((exception, cmd, parseResult) -> {
      cmd.getErr().println(cmd.getColorScheme().errorText("code-review: " + FailureCapture.describe(exception)));
      return 1;
    });
    final int exitCode = commandLine.execute(args);
    System.exit(exitCode);
  }

  private static void hideGenerateCompletionHelp(final CommandLine commandLine) {
    final CommandLine generateCompletion = commandLine.getSubcommands().get("generate-completion");
    if (generateCompletion != null) {
      generateCompletion.getCommandSpec().usageMessage().hidden(true);
    }
  }
}