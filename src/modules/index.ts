// The list of apps the hub offers. To add one: create src/modules/<app>/index.ts following
// ./types.ts (see ../../MODULES.md) and add it here. Nothing else changes.
// The phone's apps are not here: they only answer Arka on the phone, by signed IPC (FAMILIA.md §3). The hub never
// reaches a phone, so an attack on its public address cannot reach one either.
import { type HubModule } from "./types.ts";
import { notesModule } from "./notes/index.ts";
import { utilsModule } from "./utils/index.ts";

export const modules: HubModule[] = [notesModule, utilsModule];
