package com.zirakusa.gatewayhub.assistant

/** Who understands what is said. RULES: Lucía's own rules (instant, offline, no model). MODEL: the local model reads
 * everything and turns it into her orders or talks. BOTH: the rules first, the model for what they miss. */
/** Arka's three chats: only Lucía's rules answer, only the phone's model, or the person's own exit. */
enum class ChatKind { ASSISTANT, MODEL, API; companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } ?: ASSISTANT } }

enum class AnswerMode { RULES, MODEL, BOTH; companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } ?: BOTH } }

/** How the model carries out what it understood. FEELINGS: as Lucía's own orders (her rules do them and ask «¿…?»).
 * MCP: it picks a family app's tool itself (what changes something shows a card first). AUTO: orders first, MCP if none. */
enum class Interpreter { FEELINGS, MCP, AUTO; companion object { fun from(s: String?) = entries.firstOrNull { it.name == s } ?: FEELINGS } }
