import {GitHubIngestionSettings} from "@ontrack/extensions/github/GitHubIngestionSettings";
import {AgentMarkersSettings} from "@ontrack/extensions/scm/AgentMarkersSettings";
import {AgentWriteModeSettings} from "@ontrack/extensions/ai/AgentWriteModeSettings";

export class OntrackSettings {
    constructor(ontrack) {
        this.ontrack = ontrack
        this.gitHubIngestion = new GitHubIngestionSettings(ontrack)
        this.agentMarkers = new AgentMarkersSettings(ontrack)
        this.agentWriteModes = new AgentWriteModeSettings(ontrack)
    }
}
