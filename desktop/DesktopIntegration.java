package com.blacklabs.appmechanic;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Explicit boundary between the Studio desktop and external APK modification engines.
 * No implementation is registered by default. An adapter must provide real operations.
 */
interface DesktopIntegration {
    enum Operation { ANALYZE, MODIFY, REBUILD, SIGN, EXPORT }
    interface Progress {
        void report(String stage,int percent);
        boolean cancelled();
    }
    final class Request {
        final Operation operation;
        final Path sourceApk, projectDirectory, destination;
        final String reviewedProposal;
        Request(Operation operation,Path sourceApk,Path projectDirectory,Path destination,String reviewedProposal){
            this.operation=Objects.requireNonNull(operation);
            this.sourceApk=sourceApk;
            this.projectDirectory=projectDirectory;
            this.destination=destination;
            this.reviewedProposal=reviewedProposal;
        }
    }
    final class Result {
        final Path artifact;
        final String description;
        Result(Path artifact,String description){
            this.artifact=artifact;
            this.description=Objects.requireNonNull(description);
        }
    }
    boolean supports(Operation operation);
    Result execute(Request request,Progress progress) throws Exception;
}
