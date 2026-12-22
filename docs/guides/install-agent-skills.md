# Install the agent skills

The skills tell an AI agent how to use `modbus` safely.

1. Go to the project of the agent.
2. Show what the install would write:

   ```
   modbus skills install --agent claude --dry-run
   ```

3. Install:

   ```
   modbus skills install --agent claude
   ```

Use `--agent generic` for agents that read `.agents/skills`, `--scope user` for all your projects, or `--dir` for
another directory.

After a new version of `modbus`, run `modbus skills update`. A file that you changed is kept.
`modbus skills list` shows the skills and where they are.
