package edu.thapar.campusfinder.model;

import edu.thapar.campusfinder.exception.ProjectException;

/** No public setters: only an identified participant can confirm their own side. */
public final class Handover {
  private final String ownerId, finderId, lostId, foundId;
  private boolean ownerConfirmed, finderConfirmed;

  public Handover(
      String ownerId,
      String finderId,
      String lostId,
      String foundId,
      boolean ownerConfirmed,
      boolean finderConfirmed) {
    this.ownerId = ownerId;
    this.finderId = finderId;
    this.lostId = lostId;
    this.foundId = foundId;
    this.ownerConfirmed = ownerConfirmed;
    this.finderConfirmed = finderConfirmed;
  }

  public void confirm(String signedInUserId) {
    if (signedInUserId.equals(ownerId)) {
      if (ownerConfirmed) throw new ProjectException(409, "You already confirmed this handover.");
      ownerConfirmed = true;
    } else if (signedInUserId.equals(finderId)) {
      if (finderConfirmed) throw new ProjectException(409, "You already confirmed this handover.");
      finderConfirmed = true;
    } else throw new ProjectException(403, "Only the owner and finder can confirm.");
  }

  public void revoke(String signedInUserId) {
    if (isComplete()) throw new ProjectException(409, "A completed handover cannot be reopened.");
    if (signedInUserId.equals(ownerId)) ownerConfirmed = false;
    else if (signedInUserId.equals(finderId)) finderConfirmed = false;
    else throw new ProjectException(403, "Only participants can change their confirmation.");
  }

  public boolean isComplete() {
    return ownerConfirmed && finderConfirmed;
  }

  public boolean isOwnerConfirmed() {
    return ownerConfirmed;
  }

  public boolean isFinderConfirmed() {
    return finderConfirmed;
  }

  public boolean includesReport(String id) {
    return lostId.equals(id) || foundId.equals(id);
  }
}
