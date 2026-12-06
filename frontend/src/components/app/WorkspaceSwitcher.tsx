// Copyright 2026 LinkedNodeDigital
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

"use client"

import { useEffect, useMemo, useState } from "react"
import { useTranslations } from "next-intl"
import { ChevronDown, Loader2, Search } from "lucide-react"
import { useAuthStore } from "@/components/providers/StoreProvider"
import { listWorkspacesApi, switchWorkspaceApi } from "@/lib/auth-api"
import { WORKSPACES_CHANGED_EVENT } from "@/lib/workspace-events"
import type { WorkspaceSummary } from "@/types"
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu"
import { cn } from "@/lib/utils"

let workspaceCache: { accessToken: string; workspaces: WorkspaceSummary[] } | null = null

function cachedWorkspaces(accessToken: string | null) {
  return accessToken && workspaceCache?.accessToken === accessToken
    ? workspaceCache.workspaces
    : []
}

/**
 * Active-workspace picker. Switching re-issues the session token scoped to
 * the chosen workspace, then reloads the route so every workspace-scoped
 * surface (chat, documents, users) refetches against the new context.
 */
export function WorkspaceSwitcher() {
  const t = useTranslations("WorkspaceSwitcher")
  const user = useAuthStore((s) => s.user)
  const accessToken = useAuthStore((s) => s.accessToken)
  const setAuth = useAuthStore((s) => s.setAuth)
  const [workspaces, setWorkspaces] = useState<WorkspaceSummary[]>(() => cachedWorkspaces(accessToken))
  const [open, setOpen] = useState(false)
  const [switching, setSwitching] = useState(false)
  const [query, setQuery] = useState("")

  useEffect(() => {
    if (!accessToken) return
    let active = true
    const refreshWorkspaces = () => {
      listWorkspacesApi(accessToken)
        .then((list) => {
          if (!active) return
          workspaceCache = { accessToken, workspaces: list }
          setWorkspaces(list)
        })
        .catch(() => {
          if (active) setWorkspaces([])
        })
    }
    const handleWorkspacesChanged = () => {
      workspaceCache = null
      refreshWorkspaces()
    }

    refreshWorkspaces()
    window.addEventListener(WORKSPACES_CHANGED_EVENT, handleWorkspacesChanged)
    return () => {
      active = false
      window.removeEventListener(WORKSPACES_CHANGED_EVENT, handleWorkspacesChanged)
    }
  }, [accessToken])

  const filteredWorkspaces = useMemo(() => {
    const needle = query.trim().toLocaleLowerCase()
    if (!needle) return workspaces
    return workspaces.filter((workspace) => {
      const values = [workspace.name, workspace.slug]
      if (workspace.slug === "general" || workspace.name.toLowerCase() === "general") {
        values.push(t("general"))
      }
      return values.some((value) => value.toLocaleLowerCase().includes(needle))
    })
  }, [query, t, workspaces])

  if (!user || workspaces.length === 0) return null

  const activeWorkspace = workspaces.find(
    (workspace) => workspace.id === user.activeWorkspaceId,
  )

  async function selectWorkspace(target: WorkspaceSummary) {
    if (target.id === user?.activeWorkspaceId) {
      setOpen(false)
      return
    }
    setSwitching(true)
    try {
      const res = await switchWorkspaceApi(target.id, accessToken)
      setAuth(res.user, res.accessToken)
      window.location.reload()
    } catch (err) {
      console.error("Workspace switch failed", err)
      setSwitching(false)
      setOpen(false)
    }
  }
  const displayName = (ws: WorkspaceSummary | undefined) => {
    if (!ws) return "";
    if (ws.slug === "general" || ws.name.toLowerCase() === "general") {
      return t("general");
    }
    return ws.name;
  };


  return (
    <DropdownMenu
      open={open}
      onOpenChange={(nextOpen) => {
        setOpen(nextOpen)
        if (!nextOpen) setQuery("")
      }}
    >
      <DropdownMenuTrigger
        render={
          <button
            type="button"
            className="ov-workspace-trigger"
            aria-label={t("label")}
          />
        }
      >
        <span className="min-w-0 flex-1 truncate text-left">
          {displayName(activeWorkspace) || user.activeWorkspaceId}
        </span>
        {switching ? (
          <Loader2 className="size-3.5 shrink-0 animate-spin" />
        ) : (
          <ChevronDown className="size-3.5 shrink-0" strokeWidth={2.2} />
        )}
      </DropdownMenuTrigger>
      <DropdownMenuContent
        align="start"
        className="ov-workspace-menu w-64 p-0"
        style={{ maxHeight: "min(65vh, 22rem, var(--available-height, 22rem))", overflow: "hidden" }}
      >
        <DropdownMenuGroup>
          <DropdownMenuLabel className="px-3 pb-1 pt-2">{t("workspaces")}</DropdownMenuLabel>
          <div className="border-b border-border/60 px-2 pb-2">
            <div className="relative">
              <Search className="ov-workspace-search-icon pointer-events-none absolute left-2 top-1/2 size-3.5 -translate-y-1/2" />
              <input
                autoFocus
                type="text"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                onClick={(event) => event.stopPropagation()}
                onKeyDown={(event) => {
                  if (event.key === "Escape") {
                    setOpen(false)
                    setQuery("")
                    return
                  }
                  event.stopPropagation()
                }}
                placeholder={t("searchPlaceholder")}
                aria-label={t("searchPlaceholder")}
                className="ov-workspace-search w-full rounded-md py-1.5 pl-7 pr-2 text-sm outline-none transition-colors"
              />
            </div>
          </div>
          <div className="ov-workspace-menu-scroll max-h-[min(50vh,15rem)] overflow-y-auto overscroll-contain p-1">
            {filteredWorkspaces.map((workspace) => (
              <DropdownMenuItem
                key={workspace.id}
                onClick={() => void selectWorkspace(workspace)}
                onSelect={() => void selectWorkspace(workspace)}
                className={cn(
                  "justify-between",
                  workspace.id === user.activeWorkspaceId && "font-medium",
                )}
              >
                <span className="truncate">{displayName(workspace)}</span>
                <span className="ov-workspace-role ml-2 text-xs">
                  {workspace.role === "WORKSPACE_ADMIN" ? t("admin") : t("member")}
                </span>
              </DropdownMenuItem>
            ))}
            {filteredWorkspaces.length === 0 && (
              <p className="px-2 py-4 text-center text-xs text-muted-foreground">
                {t("noResults")}
              </p>
            )}
          </div>
        </DropdownMenuGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
