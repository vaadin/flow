#!/bin/bash

# Usage: update-frontend-dependencies.sh [flow-checkout]
# The checkout defaults to the one this script is in. Passing it lets the
# frontend update workflow run this copy of the script on every branch.
scriptDir=$(dirname $0)
repoDir=${1:-$scriptDir/..}
depsFolder=$repoDir/flow-server/src/main/resources/com/vaadin/flow/server/frontend/dependencies

ncuVersion=22.2.3
# Skip versions younger than this. Must be at least the minimum frontend
# package age that Flow enforces on npm install (Options default: 1 day),
# or the created PR fails its first build because npm refuses to install
# the too-new package.
cooldown=1

# Get current git branch
currentBranch=$(git -C "$repoDir" rev-parse --abbrev-ref HEAD)

# Determine update strategy based on branch
if [ "$currentBranch" = "main" ]; then
  updateTarget="latest"
else
  updateTarget="minor"
fi

# Packages to never auto-update on this branch (space separated patterns).
# @vaadin/common-frontend releases newer than 0.0.19 are not compatible with
# Vaadin 23 and 24, so it must never be auto-updated on the 23.x and 24.x
# maintenance branches.
# TypeScript 5.9 declares HTMLElement.autocorrect as a boolean. That conflicts
# with the field mixins of the 24.5 and 24.6 web components and drops all props
# of TextField and related React components. Those branches stay on TypeScript
# 5.8 until their web components carry vaadin/web-components#9870.
reject=""
case "$currentBranch" in
  24.5|24.6) reject="@vaadin/common-frontend typescript" ;;
  23.*|24.*) reject="@vaadin/common-frontend" ;;
esac

# Packages capped at minor on every branch. They are excluded from the main
# update pass below and updated separately with a forced "minor" target, which
# keeps patches/minors flowing while blocking the next major.
# - @babel/*: Babel 8 is not compatible, so it must stay on the 7.x line.
minorFilter="@babel/*"
mainReject="$minorFilter${reject:+ $reject}"

echo "Current branch: $currentBranch"
echo "Update strategy: $updateTarget"
echo "Rejected packages (main pass): $mainReject"
echo "Capped at minor: $minorFilter"

for a in "$depsFolder"/*
do
  pushd $a
  npx npm-check-updates@$ncuVersion -u -t "$updateTarget" --cooldown $cooldown --reject "$mainReject"
  # Never cross into a major that is not compatible yet.
  npx npm-check-updates@$ncuVersion -u -t minor --cooldown $cooldown --filter "$minorFilter"
  popd
done

# Check for deprecated packages after updates
echo ""
echo "Checking for deprecated packages..."
deprecationFound=false
deprecationDetails=""

for a in "$depsFolder"/*
do
  pushd $a > /dev/null
  folderName=$(basename "$a")

  # Run npm-check-updates with --no-deprecated to find deprecated packages
  deprecatedOutput=$(npx npm-check-updates@$ncuVersion --no-deprecated --cooldown $cooldown --reject "$mainReject" 2>&1)

  # Check if there are any deprecated packages (output will contain package names if found)
  if echo "$deprecatedOutput" | grep -q "deprecated"; then
    echo "⚠️ Deprecated packages found in $folderName:"
    echo "$deprecatedOutput"
    deprecationFound=true
    deprecationDetails+="$folderName:"$'\n'
    deprecationDetails+="$(echo "$deprecatedOutput" | grep "deprecated")"$'\n'
  else
    echo "✓ No deprecated packages in $folderName"
  fi

  popd > /dev/null
done

if [ "$deprecationFound" = true ]; then
  echo ""
  echo "WARNING: Deprecated packages detected!"
  echo "On maintenance branches, deprecated packages cannot be auto-updated to major versions."
  echo "Please review and update these packages manually."

  # Expose the warning so the workflow can include it in the commit message
  if [ -n "$GITHUB_ENV" ]; then
    {
      echo "DEPRECATION_WARNING<<DEPRECATION_WARNING_EOF"
      echo ""
      echo "Warning: deprecated packages detected. They cannot be auto-updated to"
      echo "major versions on maintenance branches and need manual review:"
      echo "$deprecationDetails"
      echo "DEPRECATION_WARNING_EOF"
    } >> "$GITHUB_ENV"
  fi
fi
