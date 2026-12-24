import {
  schemaMigrations,
  createTable,
  addColumns,
} from '@nozbe/watermelondb/Schema/migrations';

export default schemaMigrations({
  migrations: [
    // Initial migration is handled by the schema
    // Version 2 only added PalsHub tables, which this app never had
    {
      toVersion: 2,
      steps: [],
    },
    // Migration to version 3: Add local_pals table
    {
      toVersion: 3,
      steps: [
        createTable({
          name: 'local_pals',
          columns: [
            {name: 'name', type: 'string'},
            {name: 'system_prompt', type: 'string'},
            {name: 'original_system_prompt', type: 'string', isOptional: true},
            {name: 'is_system_prompt_changed', type: 'boolean'},
            {name: 'use_ai_prompt', type: 'boolean'},
            {name: 'default_model', type: 'string', isOptional: true}, // JSON stringified
            {name: 'prompt_generation_model', type: 'string', isOptional: true}, // JSON stringified
            {name: 'generating_prompt', type: 'string', isOptional: true},
            {name: 'color', type: 'string', isOptional: true}, // JSON stringified [string, string]
            {name: 'capabilities', type: 'string'}, // JSON stringified PalCapabilities
            {name: 'parameters', type: 'string'}, // JSON stringified Record<string, any>
            {name: 'parameter_schema', type: 'string'}, // JSON stringified ParameterDefinition[]
            {name: 'source', type: 'string'}, // 'local'
            {name: 'generation_settings', type: 'string', isOptional: true}, // JSON stringified
            {name: 'created_at', type: 'number'},
            {name: 'updated_at', type: 'number'},
          ],
        }),
      ],
    },
    // Migration to version 4: Add description column to local_pals
    {
      toVersion: 4,
      steps: [
        addColumns({
          table: 'local_pals',
          columns: [{name: 'description', type: 'string', isOptional: true}],
        }),
      ],
    },
    // Migration to version 5: Add thumbnail_url column to local_pals
    {
      toVersion: 5,
      steps: [
        addColumns({
          table: 'local_pals',
          columns: [{name: 'thumbnail_url', type: 'string', isOptional: true}],
        }),
      ],
    },
    // Migration to version 6: Add settings_source column to chat_sessions
    {
      toVersion: 6,
      steps: [
        addColumns({
          table: 'chat_sessions',
          columns: [
            {name: 'settings_source', type: 'string', isOptional: true},
          ],
        }),
      ],
    },
    // Migration to version 7: Add pact and greeting columns to local_pals
    {
      toVersion: 7,
      steps: [
        addColumns({
          table: 'local_pals',
          columns: [
            {name: 'pact', type: 'string', isOptional: true}, // JSON stringified { talents: TalentRef[] }
            {name: 'greeting', type: 'string', isOptional: true}, // JSON stringified Pal['greeting']
          ],
        }),
      ],
    },
    // Migration to version 8: Add pinned column to chat_sessions
    {
      toVersion: 8,
      steps: [
        addColumns({
          table: 'chat_sessions',
          columns: [{name: 'pinned', type: 'boolean'}],
        }),
      ],
    },
  ],
});
