package io.permit.sdk.api.models;

import java.util.ArrayList;

/**
 * A model of the first API version. No SDK method uses it.
 *
 * @deprecated Removed in 3.0. Use the array that {@link io.permit.sdk.api.RoleAssignmentsApi}
 *     returns from its list methods.
 */
@Deprecated
public class RoleAssignmentList {
    public String url = null;
    public ArrayList<RoleAssignmentModel> data = null;
}
